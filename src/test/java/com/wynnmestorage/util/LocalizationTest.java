package com.wynnmestorage.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class LocalizationTest {
    private static final List<String> LOCALES = List.of("en_us", "ru_ru", "fr_fr", "es_es");
    private static final Type MAP_TYPE = new TypeToken<Map<String, String>>() {}.getType();
    private static final Pattern FORMAT_SPEC = Pattern.compile("%(?:\\d+\\$)?[sd]");
    private static final Pattern CODE_KEY_PATTERN = Pattern.compile("\"(wynnmestorage\\.[a-z0-9._]+)\"");

    @Test
    void allLocalesHaveIdenticalKeysValidFormatsAndNonEmptyValues() throws IOException {
        Map<String, String> en = loadLocale("en_us");
        assertFalse(en.isEmpty(), "en_us.json must not be empty");

        for (String locale : LOCALES) {
            Map<String, String> map = loadLocale(locale);
            assertEquals(en.keySet(), map.keySet(), "Key mismatch in " + locale + ".json");

            for (Map.Entry<String, String> entry : map.entrySet()) {
                String key = entry.getKey();
                String val = entry.getValue();
                assertNotNull(val, locale + ":" + key + " is null");
                assertFalse(val.isBlank(), locale + ":" + key + " is blank");

                int enArgs = countPlaceholders(en.get(key));
                int locArgs = countPlaceholders(val);
                assertEquals(enArgs, locArgs,
                        "Placeholder count mismatch for " + key + " in " + locale + ".json");

                Object[] dummy = new Object[locArgs];
                for (int i = 0; i < locArgs; i++) {
                    dummy[i] = "X";
                }
                String formatted = String.format(val, dummy);
                assertFalse(formatted.isEmpty(), "Formatted string empty for " + locale + ":" + key);
            }
        }
    }

    @Test
    void russianRuleWarningMatchesExactRequiredText() throws IOException {
        Map<String, String> ru = loadLocale("ru_ru");
        assertEquals(
                "Внимание! Вы используете настройки, которые запрещены правилами сервера. "
                        + "Автор мода не несёт ответственности за ваши действия. Продолжайте на свой страх и риск",
                ru.get("wynnmestorage.warning.body"));
    }

    @Test
    void everyTranslationKeyReferencedInJavaExistsInEnUs() throws IOException {
        Map<String, String> en = loadLocale("en_us");
        Path javaRoot = Path.of("src", "main", "java");
        assertTrue(Files.isDirectory(javaRoot), "Expected src/main/java to exist");

        Set<String> referenced = new TreeSet<>();
        try (Stream<Path> walk = Files.walk(javaRoot)) {
            for (Path file : walk.filter(p -> p.toString().endsWith(".java")).toList()) {
                String content = Files.readString(file, StandardCharsets.UTF_8);
                Matcher m = CODE_KEY_PATTERN.matcher(content);
                while (m.find()) {
                    String candidate = m.group(1);
                    if (!candidate.endsWith(".json")) {
                        referenced.add(candidate);
                    }
                }
            }
        }

        assertFalse(referenced.isEmpty(), "Expected translation keys in Java sources");
        List<String> missing = new ArrayList<>();
        for (String key : referenced) {
            if (!en.containsKey(key)) {
                missing.add(key);
            }
        }
        assertTrue(missing.isEmpty(), "Missing keys in en_us.json: " + missing);
    }

    private static Map<String, String> loadLocale(String locale) throws IOException {
        String resource = "/assets/wynnmestorage/lang/" + locale + ".json";
        try (InputStream in = LocalizationTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "Missing localization resource: " + resource);
            try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                Map<String, String> map = new Gson().fromJson(reader, MAP_TYPE);
                assertNotNull(map, "Failed to parse JSON: " + resource);
                return map;
            }
        }
    }

    private static int countPlaceholders(String value) {
        String stripped = value.replace("%%", "");
        Matcher m = FORMAT_SPEC.matcher(stripped);
        int count = 0;
        while (m.find()) {
            count++;
        }
        return count;
    }
}
