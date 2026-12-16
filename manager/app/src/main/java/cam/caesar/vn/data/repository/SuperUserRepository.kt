package cam.caesar.vn.data.repository

import cam.caesar.vn.data.model.AppInfo
import cam.caesar.vn.data.model.AppList

interface SuperUserRepository {
    suspend fun getAppList(): Result<AppList>
    suspend fun refreshProfiles(currentApps: List<AppInfo>): Result<List<AppInfo>>
}
