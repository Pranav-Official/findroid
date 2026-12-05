package dev.jdtech.jellyfin.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.FindroidUserDataDto
import dev.jdtech.jellyfin.models.User
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import kotlinx.coroutines.CancellationException
import org.jellyfin.sdk.model.api.UpdateUserItemDataDto
import timber.log.Timber

@HiltWorker
class SyncWorker
@AssistedInject
constructor(
    @Assisted private val context: Context,
    @Assisted private val workerParams: WorkerParameters,
    val database: ServerDatabaseDao,
    val appPreferences: AppPreferences,
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        var needsRetry = false

        // A dedicated API instance: the worker walks every server/user, so it must not
        // reconfigure the app's singleton client. It shares the process-wide OkHttp base
        // client (connection pool + HTTP cache), so no extra TLS handshakes are paid.
        val jellyfinApi =
            JellyfinApi(
                androidContext = context.applicationContext,
                requestTimeout = appPreferences.getValue(appPreferences.requestTimeout),
                connectTimeout = appPreferences.getValue(appPreferences.connectTimeout),
                socketTimeout = appPreferences.getValue(appPreferences.socketTimeout),
            )

        val servers = database.getServers()

        for (server in servers) {
            val serverWithAddressesAndUsers =
                database.getServerWithAddressesAndUsers(server.id) ?: continue
            val serverAddress =
                serverWithAddressesAndUsers.addresses.firstOrNull {
                    it.id == server.currentServerAddressId
                } ?: continue
            for (user in serverWithAddressesAndUsers.users) {
                jellyfinApi.useServer(
                    serverWithAddressesAndUsers.server,
                    serverAddress.address,
                    user,
                )
                // Only the rows actually marked for sync are loaded; no full-table hydration.
                val pending = database.getPendingUserData(user.id)
                for (userData in pending) {
                    if (!syncUserData(jellyfinApi, user, userData)) {
                        needsRetry = true
                    }
                }
            }
        }

        return if (needsRetry) Result.retry() else Result.success()
    }

    private suspend fun syncUserData(
        jellyfinApi: JellyfinApi,
        user: User,
        userData: FindroidUserDataDto,
    ): Boolean {
        return try {
            jellyfinApi.userDataApi.updateItemUserData(
                itemId = userData.itemId,
                userId = user.id,
                data =
                    UpdateUserItemDataDto(
                        playbackPositionTicks = userData.playbackPositionTicks,
                        isFavorite = userData.favorite,
                        played = userData.played,
                    ),
            )

            database.setUserDataToBeSynced(user.id, userData.itemId, false)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to sync user data for item ${userData.itemId}")
            false
        }
    }
}
