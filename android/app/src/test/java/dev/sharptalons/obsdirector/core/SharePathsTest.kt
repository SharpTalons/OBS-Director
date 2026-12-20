package dev.sharptalons.obsdirector.core

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every folder the app shares a file from must be listed in share_paths.xml, or Android's
 * FileProvider refuses the file and the app crashed (the videos the PC made, 0.26.1).
 */
class SharePathsTest {
    private fun listed(): Set<String> {
        val xml = listOf("src/main/res/xml/share_paths.xml", "app/src/main/res/xml/share_paths.xml")
            .map(::File).first { it.exists() }
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml)
        val out = mutableSetOf<String>()
        val nodes = doc.documentElement.childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            if (n.nodeType != org.w3c.dom.Node.ELEMENT_NODE) continue
            val path = n.attributes.getNamedItem("path").nodeValue.trimEnd('/')
            out += "${n.nodeName}:$path"
        }
        return out
    }

    @Test fun clipAudioAndLogCanBeShared() {
        assertTrue(listed().containsAll(listOf("files-path:exports", "files-path:aac")))
    }

    @Test fun videosFromThePcCanBeShared() {
        assertTrue("files/videos is missing", "files-path:videos" in listed())
    }

    @Test fun clipStudioVideosCanBeShared() {
        assertTrue("cache/studio is missing", "cache-path:studio" in listed())
    }
}
