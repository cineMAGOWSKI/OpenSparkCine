package android.os

public object SystemClock {
    public fun uptimeMillis(): Long = System.nanoTime() / 1_000_000
    public fun elapsedRealtime(): Long = uptimeMillis()
}

public object Build {
    public object VERSION {
        /** Desktopowy Compose ma warstwy i efekty z gałęzi API 31+. */
        @JvmField
        public val SDK_INT: Int = 34
    }
}
