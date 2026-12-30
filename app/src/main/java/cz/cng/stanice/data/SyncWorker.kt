package cz.cng.stanice.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Runs as soon as there is a connection, also after the app was closed. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val repo = Repo.get(applicationContext)
        val token = repo.token() ?: return@withContext Result.success()
        try {
            val gh = GitHub(repo.local.value.dataRepo, token)
            syncData(gh, repo::mergeRemote)
            uploadPhotos(repo, gh)
            repo.syncResult(null)
            Result.success()
        } catch (e: SyncException) {
            repo.syncResult(e.message)
            Result.success()
        } catch (e: IOException) {
            repo.syncResult("Bez připojení, záloha se dokončí později")
            Result.retry()
        }
    }

    private fun uploadPhotos(repo: Repo, gh: GitHub) {
        val wanted = repo.data.value.visible.flatMap { it.photos.values }.toSet()
        for (name in wanted - repo.uploadedPhotos()) {
            val file = File(repo.photoDir, name)
            if (!file.exists()) continue
            // A refused write means the photo is already there; names are unique and never change.
            gh.write("photos/$name", file.readBytes(), null, "Fotka $name")
            repo.markUploaded(name)
        }
    }

    companion object {
        fun enqueue(context: Context) {
            if (!Repo.get(context).local.value.hasToken) return
            val work = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            // REPLACE: a fresh refuelling goes out at once instead of waiting behind an earlier attempt in backoff.
            // Interrupting a running upload is harmless, the next run merges again.
            WorkManager.getInstance(context).enqueueUniqueWork("sync", ExistingWorkPolicy.REPLACE, work)
        }
    }
}
