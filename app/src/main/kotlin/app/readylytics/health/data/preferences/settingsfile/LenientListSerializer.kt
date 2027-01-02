package app.readylytics.health.data.preferences.settingsfile

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder

internal typealias LenientList<T> =
    @Serializable(LenientListSerializer::class)
    List<T>

/** Skips entries this app version cannot read, such as a card that was removed since the export. */
internal class LenientListSerializer<T>(
    private val element: KSerializer<T>,
) : KSerializer<List<T>> {
    private val delegate = ListSerializer(element)
    override val descriptor = delegate.descriptor

    override fun serialize(
        encoder: Encoder,
        value: List<T>,
    ) = delegate.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): List<T> {
        if (decoder !is JsonDecoder) return delegate.deserialize(decoder)
        val entries = decoder.decodeJsonElement() as? JsonArray ?: throw SerializationException("Expected a list")
        return entries.mapNotNull { entry ->
            try {
                decoder.json.decodeFromJsonElement(element, entry)
            } catch (_: SerializationException) {
                null
            }
        }
    }
}
