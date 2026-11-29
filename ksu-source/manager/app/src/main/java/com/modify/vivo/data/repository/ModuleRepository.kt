package com.modify.vivo.data.repository

import com.modify.vivo.data.model.Module
import com.modify.vivo.data.model.ModuleUpdateInfo

interface ModuleRepository {
    suspend fun getModules(): Result<List<Module>>
    suspend fun checkUpdate(module: Module): Result<ModuleUpdateInfo>
}
