package com.haebi.focuslock

import androidx.compose.runtime.CompositionLocalProvider
import com.haebi.focuslock.update.LocalPlayUpdates
import com.haebi.focuslock.update.PlayUpdates
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.haebi.focuslock.data.GoalAlertNavigation
import com.haebi.focuslock.ui.FocusLockApp

class MainActivity : ComponentActivity() {
    private lateinit var playUpdates: PlayUpdates
    private var pendingGoalRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        playUpdates = PlayUpdates(this, savedInstanceState)
        pendingGoalRoute = if (savedInstanceState == null) GoalAlertNavigation.target(intent)
            else savedInstanceState.getString("pending_goal_route")
        enableEdgeToEdge()
        setContent {
            CompositionLocalProvider(LocalPlayUpdates provides playUpdates) {
                FocusLockApp(pendingGoalRoute) { pendingGoalRoute = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        playUpdates.cancelPendingAction()
        setIntent(intent)
        GoalAlertNavigation.target(intent)?.let { pendingGoalRoute = it }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        playUpdates.save(outState)
        outState.putString("pending_goal_route", pendingGoalRoute)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        playUpdates.resume()
    }

    override fun onPause() {
        playUpdates.pause()
        super.onPause()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        playUpdates.result(requestCode, resultCode)
    }

    override fun onDestroy() {
        playUpdates.close()
        super.onDestroy()
    }
}
