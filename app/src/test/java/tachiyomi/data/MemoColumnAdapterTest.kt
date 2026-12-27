package tachiyomi.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MemoColumnAdapterTest {
    private fun roundTrip(memo: JsonObject) = MemoColumnAdapter.decode(MemoColumnAdapter.encode(memo))

    @Test
    fun `an empty memo and a filled one come back as saved`() {
        val empty = JsonObject(emptyMap())
        val filled = JsonObject(mapOf("type" to JsonPrimitive("Manhwa")))
        assertEquals("{}", MemoColumnAdapter.encode(empty).decodeToString())
        assertEquals(empty, roundTrip(empty))
        assertEquals(filled, roundTrip(filled))
        assertEquals(empty, MemoColumnAdapter.decode("{ }".encodeToByteArray()))
    }
}
