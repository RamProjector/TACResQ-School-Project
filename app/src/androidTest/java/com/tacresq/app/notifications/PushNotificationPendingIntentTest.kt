package com.tacresq.app.notifications

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tacresq.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PushNotificationPendingIntentTest {
    @Test
    fun notificationTapParserRejectsMalformedAndOversizedIds() {
        val invalidPath = Intent().putExtra(
            TacResqFirebaseMessagingService.EXTRA_NOTIFICATION_ID,
            "../not-an-inbox-id",
        )
        val oversized = Intent().putExtra(
            TacResqFirebaseMessagingService.EXTRA_NOTIFICATION_ID,
            "x".repeat(201),
        )
        val valid = Intent().putExtra(
            TacResqFirebaseMessagingService.EXTRA_NOTIFICATION_ID,
            "12345",
        )

        assertNull(PushNotificationTap.from(invalidPath))
        assertNull(PushNotificationTap.from(oversized))
        assertEquals(PushNotificationTap("12345"), PushNotificationTap.from(valid))
    }

    @Test
    fun acknowledgementActionFlagIsPreservedByNotificationTapParser() {
        val acknowledge = Intent()
            .putExtra(TacResqFirebaseMessagingService.EXTRA_NOTIFICATION_ID, "12345")
            .putExtra(PushNotificationTap.EXTRA_ACKNOWLEDGE_ALERT, true)

        assertEquals(PushNotificationTap("12345", acknowledge = true), PushNotificationTap.from(acknowledge))
    }

    @Test
    fun notificationDataUriSeparatesPendingIntentsEvenWithSameRequestCode() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val first = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).setData(Uri.parse("tacresq://notification/inbox-101")),
            flags,
        )
        val second = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).setData(Uri.parse("tacresq://notification/inbox-102")),
            flags,
        )
        val firstAgain = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).setData(Uri.parse("tacresq://notification/inbox-101"))
                .putExtra("event_type", "updated"),
            flags,
        )

        assertNotEquals(first, second)
        assertEquals(first, firstAgain)

        first.cancel()
        second.cancel()
    }
}
