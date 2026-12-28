package android.content.res

public class Configuration(public val screenWidthDp: Int, public val screenHeightDp: Int) {
    public val orientation: Int = if (screenWidthDp >= screenHeightDp) ORIENTATION_LANDSCAPE else ORIENTATION_PORTRAIT
    public val isScreenRound: Boolean = false

    public companion object {
        public const val ORIENTATION_PORTRAIT: Int = 1
        public const val ORIENTATION_LANDSCAPE: Int = 2
    }
}
