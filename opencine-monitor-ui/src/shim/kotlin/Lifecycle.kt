// Own class name: androidx.lifecycle already ships a LifecycleKt, which would shadow this one.
@file:JvmName("ViewLifecycleShim")

package androidx.lifecycle

/** Okno desktopowe traktujemy jako zawsze wznowione. */
private object WindowOwner : LifecycleOwner {
    private val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    override val lifecycle: Lifecycle get() = registry
}

public fun android.view.View.findViewTreeLifecycleOwner(): LifecycleOwner? = WindowOwner
