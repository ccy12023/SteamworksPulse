package com.steampulse.monitor

import android.app.Application
import com.steampulse.monitor.data.network.SteamFinancialApi
import com.steampulse.monitor.data.network.SteamPortalClient
import com.steampulse.monitor.data.network.SteamPublicApi
import com.steampulse.monitor.data.storage.StateRepository
import com.steampulse.monitor.domain.PollCoordinator
import com.steampulse.monitor.service.NotificationHelper

class SteamPulseApp : Application() {

    lateinit var repository: StateRepository
        private set

    lateinit var publicApi: SteamPublicApi
        private set

    lateinit var portalClient: SteamPortalClient
        private set

    lateinit var financialApi: SteamFinancialApi
        private set

    lateinit var pollCoordinator: PollCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannels(this)
        repository = StateRepository(this)
        publicApi = SteamPublicApi()
        portalClient = SteamPortalClient()
        financialApi = SteamFinancialApi()
        pollCoordinator = PollCoordinator(
            context = this,
            repository = repository,
            publicApi = publicApi,
            portalClient = portalClient,
            financialApi = financialApi
        )
    }
}
