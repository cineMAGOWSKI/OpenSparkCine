@file:Suppress("DEPRECATION")

package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import com.opencapture.monitorui.R
import org.xml.sax.InputSource
import javax.xml.parsers.DocumentBuilderFactory

private fun resource(path: String) = requireNotNull(R::class.java.classLoader.getResourceAsStream("monitor-ui/$path")) {
    "Brak zasobu monitor-ui/$path"
}

/** Napisy z values/strings.xml OpenCine (angielskie). */
private val strings: List<String> by lazy {
    val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(resource("values/strings.xml")).getElementsByTagName("string")
    val byName = (0 until nodes.length).associate { index ->
        val node = nodes.item(index)
        node.attributes.getNamedItem("name").nodeValue to node.textContent
            .removeSurrounding("\"").replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n")
    }
    R.string.names.map { byName.getValue(it) }
}

@Composable
public fun stringResource(id: Int, vararg formatArgs: Any): String {
    val text = strings[id - 0x30000]
    return if (formatArgs.isEmpty()) text.replace("%%", "%") else String.format(java.util.Locale.US, text, *formatArgs)
}

/** Wektory Androida (ikony Lucide i asyst) rysowane przez desktopowy parser XML. */
@Composable
public fun painterResource(id: Int): Painter {
    val density = LocalDensity.current
    val vector = remember(id, density) {
        resource("drawable/${R.drawable.names[id - 0x10000]}.xml").use { loadXmlImageVector(InputSource(it), density) }
    }
    return rememberVectorPainter(vector)
}
