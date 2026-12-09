package com.smartagent.clipboard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import com.smartagent.clipboard.core.AgentGraph
import com.smartagent.clipboard.core.CaptureCoordinator
import com.smartagent.clipboard.ui.AgentApp
import com.smartagent.clipboard.ui.AgentTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AgentGraph.get(this)
        val viewModel = MainViewModel(application)

        setContent {
            AgentTheme {
                AgentApp(viewModel)
            }
        }
    }

    /** Used by the overlay service to run a capture from a user tap. */
    fun runCapture() {
        lifecycleScope.launch { CaptureCoordinator.capture(this@MainActivity, "main_screen") }
    }
}
