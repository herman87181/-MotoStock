package com.motostock.mobile.datos

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        CategoriaEntidad::class,
        ProductoEntidad::class,
        CodigoEntidad::class,
        VentaEntidad::class,
        DetalleVentaEntidad::class,
        PagoVentaEntidad::class,
        ConteoEntidad::class,
        DetalleConteoEntidad::class,
        OperacionEntidad::class,
        EfectoPendienteEntidad::class,
        EstadoLocalEntidad::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class BaseDatos : RoomDatabase() {
    abstract fun dao(): DaoMotoStock

    companion object {
        /**
         * Sin `fallbackToDestructiveMigration`: la cola contiene operaciones confirmadas
         * localmente que no pueden perderse por un cambio de esquema (I6).
         */
        fun crear(context: Context): BaseDatos =
            Room.databaseBuilder(context, BaseDatos::class.java, "motostock.db").build()
    }
}
