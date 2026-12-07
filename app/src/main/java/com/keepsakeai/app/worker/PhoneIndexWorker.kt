package com.keepsakeai.app.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.keepsakeai.app.MindSpaceApp
import com.keepsakeai.app.phone.PhoneFolders
import com.keepsakeai.app.phone.PhoneScanner
import java.util.concurrent.TimeUnit

/**
 * Keeps the phone index up to date in the background, a batch at a time, while charging or with a healthy battery.
 * Everything happens on the phone: nothing is sent anywhere.
 */
class PhoneIndexWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as MindSpaceApp
        if (!PhoneScanner.hasMedia(app) && !PhoneScanner.hasPartialMedia(app) && PhoneFolders.all(app).isEmpty()) return Result.success()
        runCatching { PhoneScanner.run(app, budget = 600) }
        return Result.success()
    }

    companion object {
        private const val NAME = "phone_index"

        fun schedule(context: Context) {
            val req = PeriodicWorkRequestBuilder<PhoneIndexWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
