package com.example.autotapper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PointF
import android.view.accessibility.AccessibilityEvent

/** שירות נגישות - הדרך החוקית באנדרואיד ללחוץ על המסך בשם המשתמש */
class TapService : AccessibilityService() {

    companion object {
        @Volatile var instance: TapService? = null
        @Volatile var busy = false
    }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    /** שולח כמה לחיצות ברצף בגל אחד */
    fun tap(points: List<PointF>) {
        if (points.isEmpty() || busy) return
        val max = GestureDescription.getMaxStrokeCount()
        val builder = GestureDescription.Builder()
        points.take(max).forEachIndexed { i, p ->
            val path = Path().apply { moveTo(p.x, p.y) }
            builder.addStroke(GestureDescription.StrokeDescription(path, i * Config.TAP_GAP_MS, 1))
        }
        busy = true
        val ok = dispatchGesture(builder.build(), object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { busy = false }
            override fun onCancelled(g: GestureDescription?) { busy = false }
        }, null)
        if (!ok) busy = false
    }
}
