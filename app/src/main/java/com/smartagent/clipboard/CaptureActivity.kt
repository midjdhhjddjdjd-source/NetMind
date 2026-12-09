package com.smartagent.clipboard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.smartagent.clipboard.core.AgentGraph
import com.smartagent.clipboard.core.CaptureCoordinator
import kotlinx.coroutines.launch

/**
 * Invisible activity: briefly gains focus so the clipboard can be read, runs
 * the capture->analyze pipeline, shows the result, and finishes immediately.
 * Reached only via explicit user taps (overlay button / notification action).
 */
class CaptureActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val graph = AgentGraph.get(this@CaptureActivity)
            val result = CaptureCoordinator.capture(this@CaptureActivity, "capture_point")
            if (result != null) {
                graph.notifications.showAnalysisResult(result)
            }
            finish()
        }
    }
}
