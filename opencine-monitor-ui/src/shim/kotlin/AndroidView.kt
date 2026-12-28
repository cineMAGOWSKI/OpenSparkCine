package android.view

public class Rect(public val top: Int = 0)

public class DisplayCutout(public val boundingRectTop: Rect = Rect())

public class WindowInsets(public val displayCutout: DisplayCutout? = null)

public class View {
    public val rootWindowInsets: WindowInsets? = null
    public val isShown: Boolean = true
    public var keepScreenOn: Boolean = false

    public fun hasWindowFocus(): Boolean = true

    public fun performHapticFeedback(feedbackConstant: Int): Boolean = false
}

public object HapticFeedbackConstants {
    public const val CLOCK_TICK: Int = 4
    public const val CONFIRM: Int = 16
    public const val LONG_PRESS: Int = 0
}

public class MotionEvent {
    public val actionIndex: Int = 0
    public val actionMasked: Int = 0
    public val pointerCount: Int = 1

    public fun getPointerId(index: Int): Int = 0
    public fun findPointerIndex(id: Int): Int = 0
    public fun getRawX(index: Int): Float = 0f
    public fun getRawY(index: Int): Float = 0f

    public companion object {
        public const val ACTION_UP: Int = 1
        public const val ACTION_CANCEL: Int = 3
        public const val ACTION_OUTSIDE: Int = 4
    }
}
