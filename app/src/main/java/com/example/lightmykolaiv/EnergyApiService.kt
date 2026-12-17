package com.example.lightmykolaiv

import retrofit2.http.GET
import retrofit2.http.Path

interface EnergyApiService {
    @GET("v2/schedule/active")
    suspend fun getActiveSchedule(): List<ScheduleResponse>

    @GET("outage-queue/by-type/{typeId}")
    suspend fun getOutageQueuesByType(@Path("typeId") typeId: Int): List<OutageQueueApiItem>
}

// Модели данных
data class ScheduleResponse(
    val id: Long? = null,
    val from: String? = null,
    val to: String? = null,
    val series: List<ScheduleSeries> = emptyList()
)

data class ScheduleSeries(
    val outage_queue_id: Int,
    val time_series_id: Int, // 1-48 (каждые 30 мин)
    val type: String? = null // "OFF", "SURE_OFF", "PROBABLY_OFF", etc.
)

data class OutageQueueApiItem(
    val id: Int,
    val name: String,
    val type_id: Int,
    val enabled: Int = 0,
    val updated_at: String? = null,
    val deleted: Int = 0
)