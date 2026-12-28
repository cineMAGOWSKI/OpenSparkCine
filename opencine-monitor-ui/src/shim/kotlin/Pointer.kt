package androidx.compose.ui.input.pointer

/** Mysz nie daje MotionEvent; gest przeciągania palety w pionowym układzie telefonu jest wtedy pomijany. */
public val PointerEvent.motionEvent: android.view.MotionEvent?
    get() = null
