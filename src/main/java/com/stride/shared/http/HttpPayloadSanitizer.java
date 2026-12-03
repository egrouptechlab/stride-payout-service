package com.stride.shared.http;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/**
 * Logs request/response bodies with secrets redacted, names redacted, and phone/account numbers
 * masked ({@code 254712***678}); {@link #summarize} never falls back to a raw, unredacted body —
 * payout has no raw-body exception route, since its provider callbacks mix a recipient's phone
 * and name in a single value (see {@link #redactSensitiveFields}). {@link #raw} exists for
 * callers that genuinely need the untouched body (none in production code; see its own tests).
 * Phone/account fields are recognised by field name only (never by value shape, which would also
 * mask generated reference codes); timestamps, messages and business identifiers are logged as-is.
 */
public final class HttpPayloadSanitizer {
    static final int MAX_BODY_BYTES = 16_384;
    private static final int MAX_DEPTH = 20;
    private static final String REDACTED = "[redacted]";
    private static final int VISIBLE_PHONE_DIGITS = 3;
    private static final int MASKED_PHONE_DIGITS = 3;
    private static final char MASK = '*';
    private static final String ITEM_VALUE_FIELD = "value";
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** Field names (underscore/case-insensitive) whose value is never logged. */
    private static final Set<String> SENSITIVE = Set.of(
            "password", "passkey", "clientid", "clientsecret", "consumerkey", "consumersecret",
            "accesstoken", "refreshtoken", "authorization", "token", "apikey", "secret",
            "securitycredential");

    /** Field names (underscore/case-insensitive) redacted whole: a partial mask gives no
     *  debugging value for a name the way it does for a phone or account number. */
    private static final Set<String> NAME_FIELDS = Set.of(
            "initiatorname", "sendername", "receiveraccountfullname", "beneficiaryname",
            "receiverpartypublicname", "recipientname");

    /** Field names (underscore/case-insensitive) masked like a phone or account number
     *  ({@code 254712***678}): recipient/sender identifiers that are useful to support
     *  partially visible. {@code recipientidentifier}/{@code phone} can hold a phone, bank
     *  account, till or paybill number depending on destination type; masked the same way
     *  regardless, since this sanitizer has no type information to pick a narrower category. */
    private static final Set<String> MASKED_FIELDS = Set.of(
            "partyb", "receiverpartyidentifier", "recipientidentifier", "phone",
            "receiveraccountno", "senderaccountno");

    /** Sibling field names that mark a {@code {name-field: ..., value: ...}} item pair
     *  (Safaricom STK's {@code Name}/{@code Value} metadata items, Daraja B2C's
     *  {@code Key}/{@code Value} result parameters). */
    private static final Set<String> ITEM_KEY_FIELDS = Set.of("name", "key");

    private HttpPayloadSanitizer() {
    }

    /**
     * The body exactly as received, decoded in the request's charset (UTF-8 if none): no parsing,
     * masking or redaction. Only line breaks are escaped so the body stays on one log line, and a
     * body past {@code MAX_BODY_BYTES} (never a real provider callback) is cut with a marker.
     */
    static String raw(byte[] body, String characterEncoding) {
        if (body.length == 0) {
            return "[empty-or-not-read]";
        }
        java.nio.charset.Charset charset;
        try {
            charset = characterEncoding == null ? java.nio.charset.StandardCharsets.UTF_8
                    : java.nio.charset.Charset.forName(characterEncoding);
        } catch (IllegalArgumentException exception) {
            charset = java.nio.charset.StandardCharsets.UTF_8;
        }
        boolean overLimit = body.length > MAX_BODY_BYTES;
        String text = new String(body, 0, Math.min(body.length, MAX_BODY_BYTES), charset)
                .replace("\r", "\\r").replace("\n", "\\n");
        return overLimit ? text + "[truncated-over-limit]" : text;
    }

    static String summarize(byte[] body, String contentType) {
        if (body.length == 0) {
            return "[empty-or-not-read]";
        }
        if (body.length > MAX_BODY_BYTES) {
            return "[body-over-limit]";
        }
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).contains("json")) {
            return "[non-json-body]";
        }
        try {
            JsonNode parsed = MAPPER.readTree(body);
            if (parsed == null || parsed.isMissingNode()) {
                return "[empty-json-body]";
            }
            String result = redactSensitiveFields(parsed, 0).toString();
            return result.length() <= MAX_BODY_BYTES ? result : "[sanitized-body-over-limit]";
        } catch (IOException exception) {
            return "[invalid-json-body]";
        }
    }

    private static JsonNode redactSensitiveFields(JsonNode node, int depth) {
        if (depth > MAX_DEPTH) {
            return TextNode.valueOf("[depth-limit]");
        }
        if (node.isObject()) {
            String itemKeyValue = itemKeyValue(node);
            boolean redactItem = isNameField(itemKeyValue);
            boolean maskItem = !redactItem && isMaskedField(itemKeyValue);
            ObjectNode result = MAPPER.createObjectNode();
            node.properties().forEach(entry -> {
                String name = normalize(entry.getKey());
                if (SENSITIVE.contains(name)) {
                    result.set(entry.getKey(), TextNode.valueOf(REDACTED));
                } else if (isNameField(name) || (redactItem && ITEM_VALUE_FIELD.equals(name))) {
                    result.set(entry.getKey(), TextNode.valueOf(REDACTED));
                } else if (isMaskedField(name) || (maskItem && ITEM_VALUE_FIELD.equals(name))) {
                    result.set(entry.getKey(), maskPhone(entry.getValue()));
                } else {
                    result.set(entry.getKey(), redactSensitiveFields(entry.getValue(), depth + 1));
                }
            });
            return result;
        }
        if (node.isArray()) {
            ArrayNode result = MAPPER.createArrayNode();
            node.forEach(value -> result.add(redactSensitiveFields(value, depth + 1)));
            return result;
        }
        return node;
    }

    /** The value of this object's {@code Name}/{@code Key} sibling field, or {@code ""} if it has none. */
    private static String itemKeyValue(JsonNode node) {
        for (var names = node.fieldNames(); names.hasNext();) {
            String name = names.next();
            if (ITEM_KEY_FIELDS.contains(normalize(name))) {
                return node.path(name).asText("");
            }
        }
        return "";
    }

    private static boolean isNameField(String name) {
        return NAME_FIELDS.contains(normalize(name));
    }

    private static boolean isMaskedField(String name) {
        String normalized = normalize(name);
        return normalized.contains("msisdn") || normalized.contains("phone") || MASKED_FIELDS.contains(normalized);
    }

    /**
     * Masks the three digits before the last three ({@code 254712345678} -> {@code 254712***678}),
     * after dropping a leading {@code +}. Numbers of six digits or fewer are masked whole. Anything
     * that isn't plain digits (a hashed MSISDN, an object) is redacted whole: a hash of a Kenyan
     * number is reversible by brute force.
     */
    private static JsonNode maskPhone(JsonNode value) {
        if (value.isNull()) {
            return value;
        }
        return TextNode.valueOf(value.isValueNode() ? maskPhoneNumber(value.asText()) : REDACTED);
    }

    /**
     * The same masking as a phone field in a logged body, for a phone number written straight into
     * a log line: {@code 254712345678} -> {@code 254712***678}, a leading {@code +} dropped, six
     * digits or fewer masked whole, anything that isn't plain digits redacted whole. Null stays null.
     */
    public static String maskPhoneNumber(String value) {
        if (value == null) {
            return null;
        }
        String text = value.strip();
        if (text.startsWith("+")) {
            text = text.substring(1);
        }
        if (!text.matches("[0-9]*")) {
            return REDACTED;
        }
        int keptPrefix = text.length() - VISIBLE_PHONE_DIGITS - MASKED_PHONE_DIGITS;
        if (keptPrefix < 0) {
            return String.valueOf(MASK).repeat(text.length());
        }
        return text.substring(0, keptPrefix) + String.valueOf(MASK).repeat(MASKED_PHONE_DIGITS)
                + text.substring(text.length() - VISIBLE_PHONE_DIGITS);
    }

    /** Keeps an arbitrary caller-supplied identifier to one safe log line, bounded in length. */
    public static String safeIdentifier(String value) {
        return value != null && value.matches("[A-Za-z0-9_.:-]{1,100}") ? value : REDACTED;
    }

    private static String normalize(String name) {
        return name.replace("_", "").toLowerCase(Locale.ROOT);
    }
}
