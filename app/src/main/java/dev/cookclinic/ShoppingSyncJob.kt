package dev.cookclinic

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

// Both Android entry points run on the main thread. The job and the screen share one writer per server.
internal object ShoppingSessions {
    private val sessions = mutableMapOf<String, WeakReference<ShoppingSession>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun get(context: Context, api: RecipeService): ShoppingSession {
        val server = api.base.toString()
        sessions[server]?.get()?.let { return it }
        val app = context.applicationContext
        val session = ShoppingSession(api, scope, cache = ShoppingCache(app, server)) { schedule(app, server) }
        sessions[server] = WeakReference(session)
        return session
    }

    fun schedule(context: Context, server: String) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        val id = server.hashCode() and Int.MAX_VALUE
        if (scheduler.getPendingJob(id) != null) return
        val extras = PersistableBundle().apply { putString("server", server) }
        val job = JobInfo.Builder(id, ComponentName(context, ShoppingSyncJob::class.java))
            .setExtras(extras)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setMinimumLatency(20_000)
            .setBackoffCriteria(30_000, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .build()
        scheduler.schedule(job)
    }
}

class ShoppingSyncJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val jobs = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val server = params.extras.getString("server") ?: return false
        val session = ShoppingSessions.get(this, CookApi(server))
        if (!session.state.value.needsSync) return false
        jobs[params.jobId] = scope.launch {
            session.synchronize()
            jobs.remove(params.jobId)
            jobFinished(params, session.state.value.needsSync)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        jobs.remove(params.jobId)?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
