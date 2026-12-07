package com.kkubunge.planlog

import android.app.Application
import com.kkubunge.planlog.data.PlanLogRepository
import com.kkubunge.planlog.network.AiTripPlannerClient
import com.kkubunge.planlog.network.PlaceSearchClient
import com.kkubunge.planlog.update.AppUpdater

class App : Application() {
    val repository: PlanLogRepository by lazy { PlanLogRepository(this) }
    val updater: AppUpdater by lazy { AppUpdater(this) }
    val placeSearchClient: PlaceSearchClient by lazy { PlaceSearchClient(this) }
    val aiTripPlannerClient: AiTripPlannerClient by lazy { AiTripPlannerClient() }
}
