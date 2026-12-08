package com.modify.vivo.core.tasks

import chromeos_update_engine.UpdateMetadata.DeltaArchiveManifest
import chromeos_update_engine.UpdateMetadata.InstallOperation
import chromeos_update_engine.UpdateMetadata.PartitionUpdate
import com.modify.vivo.core.utils.DataSourceChannel
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.security.MessageDigest

class Payload(private val channel: DataSourceChannel) {
    private val manifest: DeltaArchiveManifest
    private var dataBase = 0L

    init {
        manifest = readPayloadHeader()
    }

    fun extract(
        outputFile: File,
        partitionName: String,
        console: (String) -> Unit,
        logger: (String) -> Unit,
    ) {
        val partition = findPartition(partitionName)
        console("- Found partition ${partition.partitionName}")

        val actualHash = extractPartition(outputFile, partition, console)

        if (!partition.newPartitionInfo.hasHash()) {
            logger("Hash verification skipped")
            return
        }

        fun toHex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

        val expectedHash = partition.newPartitionInfo.hash.toByteArray()
        if (!expectedHash.contentEquals(actualHash)) {
            throw IOException(
                "Hash mismatch, expected ${toHex(expectedHash)}, but got ${toHex(actualHash)}"
            )
        }
        logger("Hash verification passed")
    }

    fun partitionNames(): List<String> = manifest.partitionsList.map { it.partitionName }

    /**
     * Extracts the KMI from the payload's boot partition with minimal reads.
     * A miss means "unknown": the install page asks for a KMI manually and
     * remote downloads pass an explicit --kmi to ksud.
     */
    fun kernelKmi(onProgress: ((String) -> Unit)? = null): String? {
        for (name in BOOT_PARTITION_NAMES) {
            val partition = manifest.partitionsList.find { it.partitionName == name } ?: continue
            kernelKmi(partition, onProgress)?.let { return it }
        }
        return null
    }

    private fun kernelKmi(
        partition: PartitionUpdate,
        onProgress: ((String) -> Unit)? = null,
    ): String? {
        // The banner can sit deep (EFI PE GKI, ~45-55% into the kernel), so
        // probe the middle op first, then fall back to the sequential walk.
        probeKernelMiddle(partition, onProgress)?.let { return it }
        return walkKernelPrefix(partition, onProgress)
    }

    /**
     * Ops map to uncompressed ranges via dst extents, so only the op covering
     * the kernel middle needs to be fetched.
     */
    private fun probeKernelMiddle(
        partition: PartitionUpdate,
        onProgress: ((String) -> Unit)?,
    ): String? {
        val ranges = opRanges(partition)
        val firstIndex = ranges.indexOfFirst { it.first == 0L }
        if (firstIndex < 0) return null
        val first = partition.operationsList[firstIndex]
        if (first.dataLength <= 0 || first.getType() !in KMI_OPERATION_TYPES) return null

        // Locate the kernel block from the first op's header.
        val header = channel.readFully(
            dataBase + first.dataOffset,
            minOf(first.dataLength, HEADER_PROBE_LIMIT),
        ) ?: return null
        val headerChunk = decodeChunk(header, first.getType()) ?: return null
        val (kernelOffset, kernelSize) = BootKernelVersion.bootKernelBlock(headerChunk) ?: return null
        if (kernelSize <= 0) return null

        val target = kernelOffset.toLong() + kernelSize / 2L
        val middleIndex = ranges.indexOfFirst { it.first <= target && target < it.second }
        if (middleIndex < 0) return null
        val count = partition.operationsCount
        // The banner can sit just left of the middle op boundary; also cover the
        // previous op.
        for (index in middleIndex downTo maxOf(0, middleIndex - 1)) {
            val operation = partition.operationsList[index]
            if (operation.dataLength <= 0 || operation.getType() !in KMI_OPERATION_TYPES) continue
            onProgress?.invoke("- Analyzing boot partition ${index + 1}/$count")
            val data = channel.readFully(
                dataBase + operation.dataOffset,
                minOf(operation.dataLength, KMI_PROBE_LIMIT),
            ) ?: return null
            val chunk = decodeChunk(data, operation.getType()) ?: continue
            BootKernelVersion.scanKmi(chunk)?.let { return it }
        }
        return null
    }

    private fun walkKernelPrefix(
        partition: PartitionUpdate,
        onProgress: ((String) -> Unit)?,
    ): String? {
        val prefix = ByteArrayOutputStream()
        var scannedPrefix = 0
        val count = partition.operationsCount
        for ((index, operation) in partition.operationsList.withIndex()) {
            if (onProgress != null && (index % 5 == 0 || index == count - 1)) {
                onProgress("- Analyzing boot partition ${index + 1}/$count")
            }
            if (operation.dataLength <= 0 || operation.dstExtentsCount == 0) continue
            val type = operation.getType()
            if (type !in KMI_OPERATION_TYPES) continue

            val readLength = minOf(operation.dataLength, KMI_PROBE_LIMIT)
            val data = channel.readFully(dataBase + operation.dataOffset, readLength) ?: return null
            val chunk = decodeChunk(data, type) ?: return null
            prefix.write(chunk)
            BootKernelVersion.parseKmiFromBootData(prefix.toByteArray(), scannedPrefix)
                ?.let { return it }
            scannedPrefix = prefix.size()
            if (prefix.size() >= KMI_PROBE_LIMIT) return null
        }
        return null
    }

    private fun decodeChunk(data: ByteArray, type: InstallOperation.Type): ByteArray? {
        return when (type) {
            InstallOperation.Type.REPLACE -> data
            InstallOperation.Type.REPLACE_BZ, InstallOperation.Type.REPLACE_XZ ->
                decompressPrefix(data, type)

            else -> null
        }
    }

    private fun opRanges(partition: PartitionUpdate): List<Pair<Long, Long>> {
        var offset = 0L
        return partition.operationsList.map { operation ->
            val size = operation.dstExtentsList.sumOf { it.numBlocks } * manifest.blockSize
            val range = offset to (offset + size)
            offset += size
            range
        }
    }

    private fun decompressPrefix(data: ByteArray, type: InstallOperation.Type): ByteArray? {
        return try {
            val stream = when (type) {
                InstallOperation.Type.REPLACE_BZ -> BZip2CompressorInputStream(ByteArrayInputStream(data))
                InstallOperation.Type.REPLACE_XZ -> XZCompressorInputStream(ByteArrayInputStream(data))
                else -> return null
            }
            stream.use { decompressPrefix(it) }
        } catch (_: Exception) {
            null
        }
    }

    private fun decompressPrefix(input: InputStream): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        try {
            while (output.size() < KMI_PROBE_LIMIT) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, minOf(read, (KMI_PROBE_LIMIT - output.size()).toInt()))
            }
        } catch (_: IOException) {
            // Truncated stream: keep the prefix decompressed so far.
        }
        return if (output.size() > 0) output.toByteArray() else null
    }

    @Throws(IOException::class)
    private fun readPayloadHeader(): DeltaArchiveManifest {
        val magicBuffer = readExactly(4, ByteOrder.BIG_ENDIAN)
        val magic = String(magicBuffer.array())
        if (magic != "CrAU") {
            throw IOException("Invalid payload: invalid magic")
        }

        val versionBuffer = readExactly(8, ByteOrder.BIG_ENDIAN)
        val version = versionBuffer.long
        if (version != 2L) {
            throw IOException("Invalid payload: unsupported version: $version")
        }

        val manifestLenBuffer = readExactly(8, ByteOrder.BIG_ENDIAN)
        val manifestLen = manifestLenBuffer.long
        if (manifestLen <= 0L || manifestLen > MAX_MANIFEST_LEN) {
            throw IOException("Invalid payload: bad manifest length $manifestLen")
        }

        val manifestSigLenBuffer = readExactly(4, ByteOrder.BIG_ENDIAN)
        val manifestSigLen = manifestSigLenBuffer.int
        if (manifestSigLen == 0) {
            throw IOException("Invalid payload: manifest signature length is zero")
        }

        if (manifestLen > Int.MAX_VALUE) throw IOException("Invalid payload: manifest too large")
        val manifestBuffer = readExactly(manifestLen.toInt(), ByteOrder.BIG_ENDIAN)
        val manifest = DeltaArchiveManifest.parseFrom(manifestBuffer.array())

        channel.position(channel.position() + manifestSigLen)

        dataBase = channel.position()

        return manifest
    }

    /**
     * 读满 [size] 字节。
     *
     * 以前每个头字段都是一次 `channel.read(buf)` 就 `flip()` 解析：
     * HTTP Range 通道完全可能短读（只填一部分），后半段是 0 —— manifest 解析失败或读到脏数据。
     */
    @Throws(IOException::class)
    private fun readExactly(size: Int, order: ByteOrder): ByteBuffer {
        val buffer = ByteBuffer.allocate(size).order(order)
        while (buffer.hasRemaining()) {
            val read = channel.read(buffer)
            if (read < 0) throw IOException("Unexpected end of payload (want $size bytes)")
        }
        buffer.flip()
        return buffer
    }

    @Throws(IOException::class)
    private fun findPartition(partitionName: String): PartitionUpdate {
        return manifest.partitionsList.find { it.partitionName == partitionName }
            ?: throw IOException("partition $partitionName not found in payload")
    }

    @Throws(IOException::class)
    private fun extractPartition(
        outputFile: File,
        partition: PartitionUpdate,
        console: (String) -> Unit,
    ): ByteArray {
        FileChannel.open(
            outputFile.toPath(),
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE,
            StandardOpenOption.READ,
            StandardOpenOption.TRUNCATE_EXISTING
        ).use { outChannel ->
            val size = partition.newPartitionInfo.size
            outChannel.write(ByteBuffer.allocate(1), size - 1)

            val count = partition.operationsCount
            partition.operationsList.forEachIndexed { index, operation ->
                if (index % 5 == 0 || index == count - 1) {
                    console("- Downloading ${index + 1}/$count")
                }
                processOperation(outChannel, operation)
            }

            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = outChannel.map(FileChannel.MapMode.READ_WRITE, 0, size)
            digest.update(buffer)
            return digest.digest()
        }
    }

    @Throws(IOException::class)
    private fun processOperation(outChannel: FileChannel, operation: InstallOperation) {
        val dataType = operation.getType()
        if (dataType == InstallOperation.Type.ZERO) {
            return
        }

        if (operation.dataLength <= 0 || operation.dstExtentsCount == 0) return

        val dataBuffer = ByteBuffer.allocate(operation.dataLength.toInt())
        // 通道可能短读（HTTP Range / 缓存层），必须循环读满，否则后面写出的是半截数据
        val dataPos = dataBase + operation.dataOffset
        var filled = 0
        while (dataBuffer.hasRemaining()) {
            val n = channel.read(dataBuffer, dataPos + filled)
            if (n <= 0) break
            filled += n
        }
        if (filled != dataBuffer.capacity()) {
            throw IOException(
                "Short read for operation: want ${dataBuffer.capacity()} bytes, got $filled"
            )
        }
        dataBuffer.flip()

        // **按第一个 extent 起算，但数据要按顺序铺满所有 extent**。
        // 以前只认 getDstExtents(0)：多 extent 的 REPLACE 操作只写了第一段，
        // 后面的分区内容全是 0 —— 刷出来的镜像直接坏掉。
        val dstExtents = operation.dstExtentsList
        val outOffset = dstExtents[0].startBlock * manifest.blockSize
        val totalCapacity = dstExtents.sumOf { it.numBlocks } * manifest.blockSize
        // 只有「单 extent」或「extent 首尾相连」时才能用一段连续写；否则逐段写。
        val contiguous = dstExtents.withIndex().all { (index, extent) ->
            index == 0 || extent.startBlock == dstExtents[index - 1].startBlock + dstExtents[index - 1].numBlocks
        }

        when (dataType) {
            InstallOperation.Type.REPLACE -> {
                if (!contiguous) {
                    // 逐 extent 切片写入。
                    // 注意类型：extent.numBlocks 是 protobuf uint64 → Long，
                    // 和 dataBuffer.capacity()/ByteBuffer.wrap 的 Int 不能直接混算。
                    var taken = 0L
                    for (extent in dstExtents) {
                        val chunk = extent.numBlocks * manifest.blockSize      // Long
                        val remain = dataBuffer.capacity().toLong() - taken    // Long
                        if (remain <= 0L) break
                        val sliceLen = minOf(chunk, remain).coerceAtLeast(0L).toInt()
                        if (sliceLen > 0) {
                            val slice = ByteBuffer.wrap(
                                dataBuffer.array(),
                                dataBuffer.arrayOffset() + taken.toInt(),
                                sliceLen,
                            )
                            var pos = extent.startBlock * manifest.blockSize
                            while (slice.hasRemaining()) {
                                val n = outChannel.write(slice, pos)
                                if (n <= 0) break
                                pos += n
                            }
                        }
                        taken += chunk
                    }
                } else {
                    outChannel.write(dataBuffer, outOffset)
                }
            }

            InstallOperation.Type.REPLACE_BZ, InstallOperation.Type.REPLACE_XZ -> {
                val inputStream = dataBuffer.array().inputStream()
                if (dataType == InstallOperation.Type.REPLACE_BZ) {
                    BZip2CompressorInputStream(inputStream)
                } else {
                    XZCompressorInputStream(inputStream)
                }.use { decompressor ->
                    val bytes = ByteArray(8192)
                    var bytesRead: Int
                    var written = 0L
                    while (decompressor.read(bytes).also { bytesRead = it } != -1) {
                        if (bytesRead == 0) continue
                        // 解压数据不能越过该操作覆盖的总大小（多 extent 时尤其要防）
                        val allowed = (totalCapacity - written).coerceAtLeast(0L).toInt()
                        if (allowed == 0) break
                        val n = minOf(bytesRead, allowed)
                        val buffer = ByteBuffer.wrap(bytes, 0, n)
                        // 跨 extent 时：单 extent（或连续）直接顺写，否则逐段定位
                        if (contiguous) {
                            outChannel.write(buffer, outOffset + written)
                        } else {
                            writeExtents(outChannel, operation, written, bytes, n)
                        }
                        written += n
                    }
                }
            }

            else -> throw IOException("Unsupported operation type: $dataType")
        }
    }

    /** 把 [length] 字节按 dst extents 顺序写到正确偏移（用于不连续的 extent 列表） */
    private fun writeExtents(
        outChannel: FileChannel,
        operation: InstallOperation,
        alreadyWritten: Long,
        bytes: ByteArray,
        length: Int,
    ) {
        var skip = alreadyWritten
        var srcPos = 0
        var remaining = length
        for (extent in operation.dstExtentsList) {
            if (remaining <= 0) break
            val extentSize = extent.numBlocks * manifest.blockSize
            if (skip >= extentSize) {
                skip -= extentSize
                continue
            }
            val offsetInExtent = skip
            skip = 0
            val capacity = (extentSize - offsetInExtent).coerceAtLeast(0L)
            val n = minOf(remaining.toLong(), capacity).toInt()
            if (n <= 0) continue
            val buffer = ByteBuffer.wrap(bytes, srcPos, n)
            outChannel.write(buffer, extent.startBlock * manifest.blockSize + offsetInExtent)
            srcPos += n
            remaining -= n
        }
    }

    companion object {
        // KMI comes from the kernel block; init_boot only carries the ramdisk.
        private val BOOT_PARTITION_NAMES = listOf("boot", "vendor_kernel_boot")
        private val KMI_OPERATION_TYPES = setOf(
            InstallOperation.Type.REPLACE,
            InstallOperation.Type.REPLACE_BZ,
            InstallOperation.Type.REPLACE_XZ,
        )
        private const val KMI_PROBE_LIMIT = 24L * 1024 * 1024
        private const val HEADER_PROBE_LIMIT = 64L * 1024

        /** manifest 大小上限（64MB）：防止坏包把 length 字段读成天文数字后 allocate 崩掉 */
        private const val MAX_MANIFEST_LEN = 64L * 1024 * 1024
    }
}
