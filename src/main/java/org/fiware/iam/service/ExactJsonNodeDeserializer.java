package org.fiware.iam.service;

import io.micronaut.core.annotation.Order;
import io.micronaut.core.order.Ordered;
import io.micronaut.core.type.Argument;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Deserializer;
import io.micronaut.serde.jackson.JacksonDecoder;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.core.JsonToken;

/**
 * Decodes {@link JsonNode} trees keeping every number exact: integers as {@link java.math.BigInteger}, floats as
 * {@link java.math.BigDecimal}. Serde's default rounds floats to {@code Double}, which would alter stored content.
 */
@Singleton
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ExactJsonNodeDeserializer implements Deserializer<JsonNode> {

	@Override
	public JsonNode deserialize(Decoder decoder, DecoderContext context, Argument<? super JsonNode> type)
			throws IOException {
		if (!(decoder instanceof JacksonDecoder jacksonDecoder)) {
			// Non-streaming decoders (e.g. re-reading an already built tree) cannot tell number tokens apart.
			return decoder.decodeNode();
		}
		return read(jacksonDecoder);
	}

	private static JsonNode read(JacksonDecoder decoder) throws IOException {
		JsonToken token = decoder.peekTokenForStreaming();
		return switch (token) {
			case START_OBJECT -> readObject(decoder.decodeObject());
			case START_ARRAY -> readArray(decoder.decodeArray());
			case VALUE_NUMBER_INT -> JsonNode.createNumberNode(decoder.decodeBigInteger());
			case VALUE_NUMBER_FLOAT -> JsonNode.createNumberNode(decoder.decodeBigDecimal());
			case VALUE_STRING -> JsonNode.createStringNode(decoder.decodeString());
			case VALUE_TRUE, VALUE_FALSE -> JsonNode.createBooleanNode(decoder.decodeBoolean());
			case VALUE_NULL -> {
				decoder.decodeNull();
				yield JsonNode.nullNode();
			}
			default -> throw decoder.createDeserializationException("Unexpected JSON token " + token, null);
		};
	}

	private static JsonNode readObject(JacksonDecoder object) throws IOException {
		Map<String, JsonNode> members = new LinkedHashMap<>();
		String key;
		while ((key = object.decodeKey()) != null) {
			members.put(key, read(object));
		}
		object.finishStructure();
		return JsonNode.createObjectNode(members);
	}

	private static JsonNode readArray(JacksonDecoder array) throws IOException {
		List<JsonNode> values = new ArrayList<>();
		while (array.hasNextArrayValue()) {
			values.add(read(array));
		}
		array.finishStructure();
		return JsonNode.createArrayNode(values);
	}
}
