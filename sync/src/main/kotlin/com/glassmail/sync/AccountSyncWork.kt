package com.glassmail.sync

import android.content.Context
import android.content.Intent
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.os.Build
import android.os.IBinder
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.glassmail.core.model.MailSyncError
import com.glassmail.core.model.MailSyncResult
import com.glassmail.domain.mail.MailRepository
import com.glassmail.domain.mail.MailAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object SyncRuntime {
    @Volatile private var repository: MailRepository? = null

    fun install(mailRepository: MailRepository) {
        repository = mailRepository
    }

    fun repository(): MailRepository? = repository
}

interface IdleSessionProvider {
    suspend fun accounts(): List<MailAccount>
    suspend fun idle(accountId: String)
    fun enqueueSync(accountId: String)
}

object IdleRuntime {
    @Volatile private var provider: IdleSessionProvider? = null
    private val sessions = mutableMapOf<String, MutableSet<Job>>()
    private val stoppedAccounts = mutableSetOf<String>()
    fun install(value: IdleSessionProvider) { provider = value }
    fun provider(): IdleSessionProvider? = provider

    fun allowAccount(accountId: String) = synchronized(this) { stoppedAccounts.remove(accountId); Unit }

    fun register(accountId: String, job: Job) {
        synchronized(this) {
            if (accountId in stoppedAccounts) job.cancel()
            else sessions.getOrPut(accountId) { mutableSetOf() }.add(job)
        }
        job.invokeOnCompletion {
            synchronized(this) {
                sessions[accountId]?.let { jobs ->
                    jobs.remove(job)
                    if (jobs.isEmpty()) sessions.remove(accountId)
                }
            }
        }
    }

    suspend fun cancelAccount(accountId: String) {
        val jobs = synchronized(this) {
            // Block a refresh that read the old account list from starting another
            // session while database removal is in progress.
            stoppedAccounts.add(accountId)
            sessions.remove(accountId)?.toList().orEmpty()
        }
        jobs.forEach { it.cancel() }
        jobs.joinAll()
    }
}

internal fun handleIdleTimeout(
    scope: CoroutineScope,
    jobs: MutableMap<String, Job>,
    stopForeground: () -> Unit,
    stopSelf: () -> Unit,
) {
    scope.cancel()
    jobs.values.forEach { it.cancel() }
    jobs.clear()
    stopForeground()
    stopSelf()
}

class ImapIdleService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val accountJobs = ConcurrentHashMap<String, Job>()
    private val refreshMutex = Mutex()
    @Volatile private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        try {
            startForeground(NOTIFICATION_ID, foregroundNotification())
            foregroundStarted = true
        } catch (_: ForegroundServiceStartNotAllowedException) {
            foregroundStarted = false
            stopSelf()
        } catch (_: SecurityException) {
            foregroundStarted = false
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!foregroundStarted) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        serviceScope.launch { refreshMutex.withLock { refreshAccountJobs(startId) } }
        return START_NOT_STICKY
    }

    private suspend fun refreshAccountJobs(startId: Int) {
        val provider = IdleRuntime.provider()
        val accounts = runCatching { provider?.accounts().orEmpty() }.getOrDefault(emptyList())
        if (provider == null || accounts.isEmpty()) {
            accountJobs.values.forEach { it.cancel() }
            accountJobs.clear()
            if (stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE)
            return
        }
        val ids = accounts.map { it.accountId }.toSet()
        (accountJobs.keys - ids).forEach { accountId -> accountJobs.remove(accountId)?.cancel() }
        accountJobs.entries.filter { it.value.isCompleted }.forEach { (id, job) -> accountJobs.remove(id, job) }
        accounts.forEach { account ->
            accountJobs.computeIfAbsent(account.accountId) { id ->
                serviceScope.launch(start = CoroutineStart.LAZY) { maintainIdle(provider, id) }.also { job ->
                    IdleRuntime.register(id, job)
                    job.start()
                }
            }
        }
    }

    private suspend fun maintainIdle(provider: IdleSessionProvider, accountId: String) {
        var retryDelay = 2_000L
        while (currentCoroutineContext().isActive) {
            try {
                if (provider.accounts().none { it.accountId == accountId }) return
                provider.idle(accountId)
                retryDelay = 2_000L
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                delay(retryDelay)
                retryDelay = (retryDelay * 2).coerceAtMost(5 * 60_000L)
            }
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Mailbox connection", NotificationManager.IMPORTANCE_MIN)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun foregroundNotification(): Notification =
        if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_glerio)
            .setContentTitle("glerio is keeping mail up to date")
            .setContentText("Secure mailbox connection is active")
            .setOngoing(true)
            .build()
        else @Suppress("DEPRECATION") Notification.Builder(this)
            .setSmallIcon(R.drawable.ic_stat_glerio)
            .setContentTitle("glerio is keeping mail up to date")
            .setOngoing(true)
            .build()

    override fun onTimeout(startId: Int, fgsType: Int) {
        handleIdleTimeout(serviceScope, accountJobs, { stopForeground(STOP_FOREGROUND_REMOVE) }, ::stopSelf)
    }

    override fun onDestroy() {
        accountJobs.values.forEach { it.cancel() }
        accountJobs.clear()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "glassmail_mailbox_idle"
        private const val NOTIFICATION_ID = 7301
    }
}

object IdleServiceController {
    fun start(context: Context) {
        val intent = Intent(context.applicationContext, ImapIdleService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= 26) context.applicationContext.startForegroundService(intent)
            else context.applicationContext.startService(intent)
        } catch (_: ForegroundServiceStartNotAllowedException) {
            // Background FGS start disallowed; periodic AccountSyncWorker covers sync.
        } catch (_: SecurityException) {
            // Missing or revoked foreground service permission; periodic AccountSyncWorker covers sync.
        }
    }
}

class AccountSyncWorker(
    appContext: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(appContext, parameters) {
    override suspend fun doWork(): Result {
        val accountId = inputData.getString(KEY_ACCOUNT_ID) ?: return Result.failure()
        return runSyncPages(
            isStopped = { isStopped },
            synchronize = { SyncRuntime.repository()?.synchronize(accountId) },
        )
    }

    companion object {
        const val KEY_ACCOUNT_ID = "account_id"
        internal const val MAX_SYNC_PAGES = 10
    }
}

internal suspend fun runSyncPages(
    maxPages: Int = AccountSyncWorker.MAX_SYNC_PAGES,
    isStopped: () -> Boolean,
    synchronize: suspend () -> MailSyncResult?,
): androidx.work.ListenableWorker.Result {
    var pages = 0
    while (pages < maxPages && !isStopped()) {
        when (val result = synchronize() ?: return androidx.work.ListenableWorker.Result.retry()) {
            // A successful page is committed before this point. Loop up to maxPages
            // while more remains, then return retry only if more still remains.
            is MailSyncResult.Success -> {
                pages++
                if (!result.hasMore) return androidx.work.ListenableWorker.Result.success()
            }
            is MailSyncResult.Failure -> return when (result.error) {
                MailSyncError.Network -> androidx.work.ListenableWorker.Result.retry()
                MailSyncError.Authentication,
                MailSyncError.MissingCredential,
                MailSyncError.Protocol,
                MailSyncError.Storage,
                -> androidx.work.ListenableWorker.Result.failure()
                // Do not turn cooperative cancellation into terminal work failure.
                MailSyncError.Cancelled -> throw CancellationException("Account sync cancelled")
            }
        }
    }
    return androidx.work.ListenableWorker.Result.retry()
}

class CacheEvictionWorker(appContext: Context, parameters: WorkerParameters) : CoroutineWorker(appContext, parameters) {
    override suspend fun doWork(): Result {
        val accountId = inputData.getString(AccountSyncWorker.KEY_ACCOUNT_ID) ?: return Result.failure()
        val repository = SyncRuntime.repository() ?: return Result.retry()
        repository.enforceCacheLimits(accountId)
        return Result.success()
    }
}

class AccountSyncScheduler(context: Context) {
    private val workManager = WorkManager.getInstance(context.applicationContext)

    fun enqueueManual(accountId: String) = enqueueUnique(accountId, "manual")

    fun enqueueStartup(accountId: String) = enqueueUnique(accountId, "startup")

    /** Replace the debounce timer so bursts of local actions produce one prompt flush. */
    fun enqueueMutation(accountId: String, delayMillis: Long) {
        val request = OneTimeWorkRequestBuilder<AccountSyncWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf(AccountSyncWorker.KEY_ACCOUNT_ID to accountId, "source" to "mutation"))
            .build()
        workManager.enqueueUniqueWork(mutationName(accountId), ExistingWorkPolicy.REPLACE, request)
    }

    fun schedulePeriodic(accountId: String) {
        val request = PeriodicWorkRequestBuilder<AccountSyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf(AccountSyncWorker.KEY_ACCOUNT_ID to accountId))
            .build()
        workManager.enqueueUniquePeriodicWork(periodicName(accountId), ExistingPeriodicWorkPolicy.KEEP, request)
        val eviction = PeriodicWorkRequestBuilder<CacheEvictionWorker>(24, TimeUnit.HOURS)
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(NetworkType.NOT_REQUIRED).build())
            .setInputData(workDataOf(AccountSyncWorker.KEY_ACCOUNT_ID to accountId))
            .build()
        workManager.enqueueUniquePeriodicWork(cacheName(accountId), ExistingPeriodicWorkPolicy.KEEP, eviction)
    }

    fun cancel(accountId: String) {
        workManager.cancelUniqueWork(oneTimeName(accountId))
        workManager.cancelUniqueWork(mutationName(accountId))
        workManager.cancelUniqueWork(periodicName(accountId))
        workManager.cancelUniqueWork(cacheName(accountId))
    }

    private fun enqueueUnique(accountId: String, source: String) {
        val request = OneTimeWorkRequestBuilder<AccountSyncWorker>()
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf(AccountSyncWorker.KEY_ACCOUNT_ID to accountId, "source" to source))
            .build()
        workManager.enqueueUniqueWork(oneTimeName(accountId), ExistingWorkPolicy.KEEP, request)
    }

    private fun mutationName(accountId: String) = "glassmail.account.$accountId.mutation-sync"
    private fun oneTimeName(accountId: String) = "glassmail.account.$accountId.sync"
    private fun periodicName(accountId: String) = "glassmail.account.$accountId.periodic-sync"
    private fun cacheName(accountId: String) = "glassmail.account.$accountId.cache-eviction"
}
