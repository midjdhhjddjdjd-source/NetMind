package com.smartagent.clipboard

import android.app.Application
import androidx.work.Configuration
import com.smartagent.clipboard.core.AgentGraph

class AgentApplication : Application(), Configuration.Provider {

    override fun onCreate() {
        super.onCreate()
        // Eagerly build the dependency graph (also creates notification channels).
        AgentGraph.get(this)
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()
}
