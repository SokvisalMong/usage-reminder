package com.vizzy.usagereminder

import android.app.Application

class UsageReminderApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.ensureInit(this)
        val graph = AppGraph
        graph.notifier.ensureChannel()
        if (graph.connectedAccounts().isNotEmpty()) {
            graph.syncScheduler.ensurePeriodicSync(graph.settingsStore.settings.value.refreshInterval)
            graph.usageRepository.rescheduleAlarms()
        }
    }
}
