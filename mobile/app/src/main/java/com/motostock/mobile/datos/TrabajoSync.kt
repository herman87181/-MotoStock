package com.motostock.mobile.datos

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.motostock.mobile.MotoStockApp
import com.motostock.mobile.red.ApiError
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Único worker de sincronización (trabajo único por nombre, política KEEP/APPEND):
 * nunca hay dos drenadores simultáneos. Requiere red; los errores transitorios se
 * reintentan con backoff exponencial de WorkManager y el mismo ID de operación.
 */
class TrabajoSync(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as MotoStockApp
        return try {
            app.contenedor.sincronizador.sincronizar()
            Result.success()
        } catch (e: ApiError) {
            // 401/403/409 no se resuelven reintentando: el estado queda visible en la UI.
            if (e.esTransitorio) Result.retry() else Result.failure()
        } catch (e: Sincronizador.SyncError) {
            Result.failure()
        }
    }

    companion object {
        private const val NOMBRE_INMEDIATO = "motostock-sync"
        private const val NOMBRE_PERIODICO = "motostock-sync-periodico"

        private val conRed = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        /** Al abrir, al volver la red, tras una operación local o por acción manual. */
        fun programar(context: Context) {
            val solicitud = OneTimeWorkRequestBuilder<TrabajoSync>()
                .setConstraints(conRed)
                // Jitter inicial para no sincronizar todos los equipos en el mismo instante.
                .setInitialDelay(Random.nextLong(0, 1500), TimeUnit.MILLISECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NOMBRE_INMEDIATO, ExistingWorkPolicy.APPEND_OR_REPLACE, solicitud)
        }

        fun programarPeriodico(context: Context) {
            val periodico = PeriodicWorkRequestBuilder<TrabajoSync>(15, TimeUnit.MINUTES)
                .setConstraints(conRed)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NOMBRE_PERIODICO, ExistingPeriodicWorkPolicy.KEEP, periodico)
        }
    }
}
