package fr.mycopilot.app.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutofillScriptsTest {
    @Test fun jsStringEscapesEverythingDangerous() {
        assertEquals("\"a\\\"b\\\\c\\n\\u003c/script\\u003e\\u2028\"", AutofillScripts.jsString("a\"b\\c\n</script> "))
    }

    @Test fun fillScriptEmbedsQuotedValuesOnly() {
        val js = AutofillScripts.fill("o'brien@x.fr", "\"); alert(1); (\"", submit = true, allowUserOnly = false)
        assertTrue(js.contains("\"o\\'brien@x.fr\""))
        assertTrue(js.contains("\"\\\"); alert(1); (\\\"\""))
        assertTrue(js.trimEnd().endsWith(",true,false)"))
    }

    @Test fun loginUrlHeuristic() {
        assertTrue(AutofillScripts.looksLikeLoginUrl("https://app.pluralsight.com/id?redirectTo=x"))
        assertTrue(AutofillScripts.looksLikeLoginUrl("https://learn.cantrill.io/sign_in"))
        assertFalse(AutofillScripts.looksLikeLoginUrl("https://www.udemy.com/course/aws-certified/"))
    }

    @Test fun presetsAreHttpsAndHaveHosts() {
        PlatformPresets.ALL.forEach {
            assertTrue(it.homeUrl.startsWith("https://"))
            assertTrue(it.hosts.isNotEmpty())
        }
    }
}
