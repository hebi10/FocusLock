package com.haebi.focuslock.ui

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Test

class GoalNotificationAvailabilityTest {
    @Test fun goalSaveFeedbackSeparatesSavedGoalAndAlertAvailability() {
        assertEquals("목표를 저장했습니다. 알림은 꺼져 있습니다.",
            goalSavedMessage(false, true, GoalNotificationAvailability.READY))
        assertEquals("목표를 저장했습니다. 알림을 받으려면 사용 정보 접근이 필요합니다.",
            goalSavedMessage(true, false, GoalNotificationAvailability.READY))
        assertEquals("목표를 저장했습니다. 알림을 받을 수 있습니다.",
            goalSavedMessage(true, true, GoalNotificationAvailability.READY))
        assertEquals("목표를 저장했습니다. 목표 알림 채널이 차단되어 있습니다.",
            goalSavedMessage(true, true, GoalNotificationAvailability.CHANNEL_BLOCKED))
    }

    @Test fun runtimeAppAndChannelAreSeparateGates() {
        assertEquals(GoalNotificationAvailability.RUNTIME_DENIED,
            classifyGoalNotifications(false, true, NotificationManager.IMPORTANCE_DEFAULT))
        assertEquals(GoalNotificationAvailability.APP_BLOCKED,
            classifyGoalNotifications(true, false, NotificationManager.IMPORTANCE_DEFAULT))
        assertEquals(GoalNotificationAvailability.CHANNEL_MISSING, classifyGoalNotifications(true, true, null))
        assertEquals(GoalNotificationAvailability.CHANNEL_BLOCKED,
            classifyGoalNotifications(true, true, NotificationManager.IMPORTANCE_NONE))
        assertEquals(GoalNotificationAvailability.READY,
            classifyGoalNotifications(true, true, NotificationManager.IMPORTANCE_DEFAULT))
    }
}
