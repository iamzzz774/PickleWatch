package com.iamzz.picklewatch.phone.core;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small strict JSON parser used to keep the phone app and its tests dependency-free.
 * Duplicate object keys, excessive nesting, invalid escapes and trailing input are rejected.
 */
public final class MiniJson {
    private static final int MAX_DEPTH = 32;

    public static final class JsonException extends Exception {
        private static final long serialVersionUID = 1L;

        public JsonException(String message) {
            super(message);
        }
    }

    private final String input;
    private int position;

    private MiniJson(String input) {
        this.input = input;
    }

    public static Map<String, Object> parseObject(String json) throws JsonException {
        if (json == null) {
            throw new JsonException("JSON 为空");
        }
        MiniJson parser = new MiniJson(json);
        parser.skipWhitespace();
        Object value = parser.readValue(0);
        parser.skipWhitespace();
        if (parser.position != json.length()) {
            throw parser.error("JSON 末尾存在多余内容");
        }
        if (!(value instanceof Map)) {
            throw parser.error("顶层 JSON 必须是对象");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>) value;
        return result;
    }

    private Object readValue(int depth) throws JsonException {
        if (depth > MAX_DEPTH) {
            throw error("JSON 嵌套过深");
        }
        skipWhitespace();
        if (position >= input.length()) {
            throw error("JSON 提前结束");
        }
        char value = input.charAt(position);
        switch (value) {
            case '{':
                return readObject(depth + 1);
            case '[':
                return readArray(depth + 1);
            case '"':
                return readString();
            case 't':
                readLiteral("true");
                return Boolean.TRUE;
            case 'f':
                readLiteral("false");
                return Boolean.FALSE;
            case 'n':
                readLiteral("null");
                return null;
            default:
                if (value == '-' || value >= '0' && value <= '9') {
                    return readNumber();
                }
                throw error("无效 JSON 值");
        }
    }

    private Map<String, Object> readObject(int depth) throws JsonException {
        position++;
        LinkedHashMap<String, Object> result = new LinkedHashMap<String, Object>();
        skipWhitespace();
        if (consume('}')) {
            return result;
        }
        while (true) {
            skipWhitespace();
            if (position >= input.length() || input.charAt(position) != '"') {
                throw error("对象键必须是字符串");
            }
            String key = readString();
            if (result.containsKey(key)) {
                throw error("JSON 包含重复字段：" + key);
            }
            skipWhitespace();
            expect(':');
            result.put(key, readValue(depth));
            skipWhitespace();
            if (consume('}')) {
                return result;
            }
            expect(',');
        }
    }

    private List<Object> readArray(int depth) throws JsonException {
        position++;
        ArrayList<Object> result = new ArrayList<Object>();
        skipWhitespace();
        if (consume(']')) {
            return result;
        }
        while (true) {
            result.add(readValue(depth));
            skipWhitespace();
            if (consume(']')) {
                return result;
            }
            expect(',');
        }
    }

    private String readString() throws JsonException {
        expect('"');
        StringBuilder result = new StringBuilder();
        while (position < input.length()) {
            char value = input.charAt(position++);
            if (value == '"') {
                return result.toString();
            }
            if (value == '\\') {
                if (position >= input.length()) {
                    throw error("字符串转义不完整");
                }
                char escaped = input.charAt(position++);
                switch (escaped) {
                    case '"':
                    case '\\':
                    case '/':
                        result.append(escaped);
                        break;
                    case 'b':
                        result.append('\b');
                        break;
                    case 'f':
                        result.append('\f');
                        break;
                    case 'n':
                        result.append('\n');
                        break;
                    case 'r':
                        result.append('\r');
                        break;
                    case 't':
                        result.append('\t');
                        break;
                    case 'u':
                        result.append(readUnicodeEscape());
                        break;
                    default:
                        throw error("无效字符串转义");
                }
            } else {
                if (value < 0x20) {
                    throw error("字符串包含控制字符");
                }
                result.append(value);
            }
        }
        throw error("字符串未结束");
    }

    private char readUnicodeEscape() throws JsonException {
        if (position + 4 > input.length()) {
            throw error("Unicode 转义不完整");
        }
        int value = 0;
        for (int index = 0; index < 4; index++) {
            char digit = input.charAt(position++);
            int decoded = Character.digit(digit, 16);
            if (decoded < 0) {
                throw error("Unicode 转义无效");
            }
            value = value * 16 + decoded;
        }
        return (char) value;
    }

    private BigDecimal readNumber() throws JsonException {
        int start = position;
        consume('-');
        if (position >= input.length()) {
            throw error("数字不完整");
        }
        if (input.charAt(position) == '0') {
            position++;
            if (position < input.length()
                    && input.charAt(position) >= '0' && input.charAt(position) <= '9') {
                throw error("数字不得包含前导零");
            }
        } else {
            readDigits(true);
        }
        if (consume('.')) {
            readDigits(true);
        }
        if (position < input.length()
                && (input.charAt(position) == 'e' || input.charAt(position) == 'E')) {
            position++;
            if (position < input.length()
                    && (input.charAt(position) == '+' || input.charAt(position) == '-')) {
                position++;
            }
            readDigits(true);
        }
        try {
            return new BigDecimal(input.substring(start, position));
        } catch (NumberFormatException exception) {
            throw error("数字无效");
        }
    }

    private void readDigits(boolean requireOne) throws JsonException {
        int start = position;
        while (position < input.length()) {
            char value = input.charAt(position);
            if (value < '0' || value > '9') {
                break;
            }
            position++;
        }
        if (requireOne && start == position) {
            throw error("数字缺少数字位");
        }
    }

    private void readLiteral(String literal) throws JsonException {
        if (!input.regionMatches(position, literal, 0, literal.length())) {
            throw error("JSON 字面量无效");
        }
        position += literal.length();
    }

    private void expect(char expected) throws JsonException {
        if (!consume(expected)) {
            throw error("应为 '" + expected + "'");
        }
    }

    private boolean consume(char expected) {
        if (position < input.length() && input.charAt(position) == expected) {
            position++;
            return true;
        }
        return false;
    }

    private void skipWhitespace() {
        while (position < input.length()) {
            char value = input.charAt(position);
            if (value != ' ' && value != '\n' && value != '\r' && value != '\t') {
                break;
            }
            position++;
        }
    }

    private JsonException error(String message) {
        return new JsonException(message + "（位置 " + position + "）");
    }
}
