package dev.madusha.sltv.core.data

import dev.madusha.sltv.core.auth.TokenStore
import dev.madusha.sltv.core.network.ApiClient
import dev.madusha.sltv.core.network.ApiPaths
import dev.madusha.sltv.core.network.dto.CategoryDto
import dev.madusha.sltv.core.network.dto.DeviceInfoDto
import dev.madusha.sltv.core.network.parse.CategoryMapper
import dev.madusha.sltv.core.network.parse.DeviceMapper
import dev.madusha.sltv.core.util.catching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Category(val name: String, val channelIds: Set<Long>)

/** Read-only account/discovery endpoints verified against the live backend (shapes still tolerant). */
class AccountRepository(private val api: ApiClient, private val tokens: TokenStore) {

    suspend fun devices(): Result<List<DeviceInfoDto>> = catching {
        val uid = (tokens.current ?: error("Not signed in")).userId
        val root = api.get("devices", ApiPaths.devices(uid))
        withContext(Dispatchers.Default) { DeviceMapper.parse(root) }
    }

    /** Category tree restricted to channels the user actually has; behind the 24 h HTTP cache. */
    suspend fun categories(lineupIds: Set<Long>): Result<List<Category>> = catching {
        val root = api.get("categories", ApiPaths.CATEGORIES, mapOf("translation" to "en"))
        withContext(Dispatchers.Default) {
            CategoryMapper.parse(root).map { c: CategoryDto -> Category(c.name, c.channelIds.intersect(lineupIds)) }
                .filter { it.channelIds.isNotEmpty() }
        }
    }
}
