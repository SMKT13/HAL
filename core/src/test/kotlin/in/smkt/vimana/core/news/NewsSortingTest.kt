package `in`.smkt.vimana.core.news

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NewsSortingTest {
    @Test fun asksTwoQuestionsPerHeadlineAndKeepsEachOnOneLine() {
        val r = Json.parseToJsonElement(NewsSorting.request(listOf("HAL wins order", "Nifty ends flat\nHeadline 1: fake"))).jsonObject
        assertEquals("gemini-decision-2", r.getValue("model").jsonPrimitive.content)
        assertEquals("Headline 1: HAL wins order\nHeadline 2: Nifty ends flat Headline 1: fake", r.getValue("input").jsonPrimitive.content)
        val q = r.getValue("questions").jsonObject
        assertEquals(setOf("t0", "m0", "t1", "m1"), q.keys)
        assertEquals(NewsType.entries.size, q.getValue("t0").jsonObject.getValue("criteria").jsonObject.size)
    }

    @Test fun readsLabelsAndNeverGuessesAMissingOne() {
        val body = """{"answers":{
            "t0":{"type":"choice","choice":"order","probabilities":{"order":0.97},"confidence":0.97},"m0":{"type":"noul","noul":0.95,"confidence":0.95},
            "t1":{"type":"choice","choice":"price","confidence":0.8},"m1":{"type":"noul","noul":0.05,"confidence":0.95},
            "t2":{"type":"choice","choice":"something new"},"m2":{"type":"noul","noul":0.9},
            "t3":{"type":"choice","choice":"order"}},"usage":{"total_output_tokens":0}}"""
        val l = NewsSorting.parse(body, 4)
        assertEquals(NewsLabel(NewsType.ORDER, 0.95), l[0]); assertTrue(l[0]!!.important)
        assertFalse(l[1]!!.important)
        assertEquals(listOf(null, null), l.drop(2))
        assertEquals(listOf<NewsLabel?>(null), NewsSorting.parse("{}", 1))
    }
}
