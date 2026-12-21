package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.messages.ravelryTimestamp
import kotlin.time.Instant
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * Reads and writes Ravelry's timestamp format (`"yyyy/MM/dd HH:mm:ss Z"`, e.g.
 * `"2026/07/03 10:00:00 +0000"`) as a nullable [Instant]. This is the only format it
 * accepts — the one [parseRavelryTimestamp] accepts.
 *
 * A JSON `null`, a blank string or a string in any other shape decodes to `null` and never
 * throws, so one bad `created_at` cannot fail a whole page of topics. This is the same
 * "treat as unknown" result the former per-consumer parsing gave.
 *
 * Writing uses the same format in UTC (whole seconds).
 */
@OptIn(ExperimentalSerializationApi::class)
object RavelryTimestampSerializer : KSerializer<Instant?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("RavelryTimestamp", PrimitiveKind.STRING).nullable

    override fun deserialize(decoder: Decoder): Instant? {
        if (!decoder.decodeNotNullMark()) {
            decoder.decodeNull()
            return null
        }
        return parseRavelryTimestamp(decoder.decodeString())
    }

    override fun serialize(encoder: Encoder, value: Instant?) {
        if (value == null) encoder.encodeNull() else encoder.encodeString(ravelryTimestamp(value.toEpochMilliseconds()))
    }
}
