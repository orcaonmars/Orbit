package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CodeFileNameTest {

    @Test
    fun python_uses_fallback_base_and_py_extension() {
        assertEquals("orbit-snippet.py", CodeFileName.suggest("python", "print('hi')"))
    }

    @Test
    fun index_greater_than_one_appends_index_suffix() {
        assertEquals("orbit-snippet-3.py", CodeFileName.suggest("python", "print('hi')", index = 3))
        assertEquals("orbit-snippet.py", CodeFileName.suggest("python", "print('hi')", index = 1))
        assertEquals("orbit-snippet.py", CodeFileName.suggest("python", "print('hi')", index = 0))
    }

    @Test
    fun unknown_blank_and_null_language_default_to_txt() {
        assertEquals("txt", CodeFileName.extensionFor(null))
        assertEquals("txt", CodeFileName.extensionFor("   "))
        assertEquals("txt", CodeFileName.extensionFor("brainfuck"))
        assertEquals("orbit-snippet.txt", CodeFileName.suggest(null, "hello"))
        assertEquals("orbit-snippet.txt", CodeFileName.suggest("unknown-lang", "hello"))
    }

    @Test
    fun language_matching_ignores_case_and_surrounding_spaces() {
        assertEquals("kt", CodeFileName.extensionFor(" Kotlin "))
        assertEquals("orbit-snippet.kt", CodeFileName.suggest(" Kotlin ", "println(1)"))
    }

    @Test
    fun kotlin_extracts_top_level_class_object_or_interface() {
        assertEquals("ChatHelper.kt", CodeFileName.suggest("kotlin", "class ChatHelper {\n}"))
        assertEquals("AppConfig.kt", CodeFileName.suggest("kt", "object AppConfig {\n    val x = 1\n}"))
        assertEquals("Repo.kt", CodeFileName.suggest("kotlin", "sealed interface Repo"))
    }

    @Test
    fun unicode_type_names_are_preserved_for_java_and_kotlin_aliases() {
        val names = listOf("Éclair", "用户", "Cafe\u0301", "Type\u0661", "\uD801\uDC00Name")
        val languages = mapOf("java" to "java", "kotlin" to "kt", "kt" to "kt", "kts" to "kts")
        for ((language, extension) in languages) {
            for (name in names) {
                assertEquals("$name.$extension", CodeFileName.suggest(language, "public class $name {}"))
            }
        }
    }

    @Test
    fun truncation_preserves_complete_unicode_characters() {
        val letter = "\uD801\uDC00"
        val fits = "A".repeat(CodeFileName.MAX_BASE_LENGTH - 2) + letter
        assertEquals(
            "$fits.java",
            CodeFileName.suggest("java", "class ${fits}Tail {}")
        )
        val prefix = "A".repeat(CodeFileName.MAX_BASE_LENGTH - 1)
        assertEquals(
            "$prefix.java",
            CodeFileName.suggest("java", "class $prefix${letter}Tail {}")
        )
    }

    @Test
    fun java_extracts_top_level_class_with_modifiers() {
        assertEquals("Main.java", CodeFileName.suggest("java", "public final class Main"))
    }

    @Test
    fun type_name_ends_at_constructor_generic_and_supertype_delimiters() {
        assertEquals("User.kt", CodeFileName.suggest("kotlin", "data class User(val id: Int)"))
        assertEquals("Box.kt", CodeFileName.suggest("kotlin", "class Box<T>(val value: T)"))
        assertEquals("Impl.kt", CodeFileName.suggest("kotlin", "class Impl: Repo"))
        assertEquals("Pair.java", CodeFileName.suggest("java", "public class Pair<A, B> {}"))
    }

    @Test
    fun dockerfile_returns_exact_dockerfile_without_extension() {
        assertEquals("", CodeFileName.extensionFor("dockerfile"))
        assertEquals("Dockerfile", CodeFileName.suggest("dockerfile", "FROM alpine:3.20"))
        assertEquals("Dockerfile", CodeFileName.suggest(" Dockerfile ", "FROM ubuntu", index = 4))
    }

    @Test
    fun cpp_and_csharp_aliases_map_to_cpp_and_cs() {
        assertEquals("cpp", CodeFileName.extensionFor("c++"))
        assertEquals("cpp", CodeFileName.extensionFor("cpp"))
        assertEquals("cpp", CodeFileName.extensionFor("cc"))
        assertEquals("cs", CodeFileName.extensionFor("c#"))
        assertEquals("cs", CodeFileName.extensionFor("cs"))
        assertEquals("cs", CodeFileName.extensionFor("csharp"))
    }

    @Test
    fun class_name_never_yields_path_characters() {
        assertEquals("orbit-snippet.kt", CodeFileName.suggest("kotlin", "class ../../evil"))
        assertEquals("orbit-snippet.java", CodeFileName.suggest("java", "public class dir/Sub"))
    }

    @Test
    fun all_supported_languages_map_to_expected_extensions() {
        val expected = mapOf(
            "kotlin" to "kt", "kt" to "kt", "kts" to "kts", "java" to "java",
            "python" to "py", "py" to "py", "javascript" to "js", "js" to "js",
            "typescript" to "ts", "ts" to "ts", "tsx" to "tsx", "jsx" to "jsx",
            "html" to "html", "css" to "css", "json" to "json",
            "yaml" to "yml", "yml" to "yml", "xml" to "xml", "sql" to "sql",
            "bash" to "sh", "sh" to "sh", "shell" to "sh", "zsh" to "sh",
            "powershell" to "ps1", "ps1" to "ps1", "pwsh" to "ps1",
            "bat" to "bat", "cmd" to "bat", "c" to "c",
            "go" to "go", "golang" to "go", "rust" to "rs", "rs" to "rs",
            "ruby" to "rb", "rb" to "rb", "php" to "php", "swift" to "swift",
            "dart" to "dart", "markdown" to "md", "md" to "md",
            "toml" to "toml", "ini" to "ini", "csv" to "csv", "r" to "r", "lua" to "lua"
        )
        for ((lang, ext) in expected) {
            assertEquals("Failed for $lang", ext, CodeFileName.extensionFor(lang))
        }
    }

    @Test
    fun long_class_name_is_capped_at_max_base_length() {
        val longName = "VeryLongClassName" + "Abc".repeat(25)
        val result = CodeFileName.suggest("kotlin", "class $longName {}")
        val base = result.substringBeforeLast('.')
        assertEquals(CodeFileName.MAX_BASE_LENGTH, base.length)
        assertEquals("kt", result.substringAfterLast('.'))
    }

    @Test
    fun odd_inputs_never_contain_forbidden_path_or_shell_characters() {
        val forbidden = listOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')
        val oddInputs = listOf(
            null to "",
            "" to "class /etc/passwd",
            "   " to "object :?*\"<>|",
            "kotlin" to "class ../../evil",
            "java" to "class C:\\Windows\\System32",
            "kotlin" to "// class FakeComment\nclass RealClass {}",
            "c++" to "int main() { return 0; }",
            "c#" to "class Program {}",
            "../evil" to "echo hi",
            "a/b\\c:d*e?f\"g<h>i|j" to "x",
            "dockerfile" to "RUN rm -rf /",
            "bash" to "#!/bin/bash\necho \"hello\"",
            "python" to "class NotUsedForPython:\n    pass",
            "kotlin" to "class ...---___",
            "kotlin" to "class " + "X".repeat(120),
            "kts" to "plugins { id(\"org.jetbrains.kotlin.jvm\") }",
            "powershell" to "Write-Host 'hi'",
            "unknown!!!" to "???",
            "\t\nRUST\t" to "fn main() {}",
            "sql" to "SELECT * FROM users WHERE name = 'a/b';"
        )
        assertEquals(20, oddInputs.size)
        for ((lang, code) in oddInputs) {
            val result = CodeFileName.suggest(lang, code, index = 2)
            assertFalse("Result '$result' must not be blank", result.isBlank())
            for (ch in forbidden) {
                assertFalse("Result '$result' contains forbidden char '$ch'", ch in result)
            }
        }
    }
    @Test
    fun windows_reserved_device_names_use_safe_fallback() {
        for (name in listOf("CON", "Prn", "AUX", "nul", "COM1", "LPT9")) {
            assertEquals("orbit-snippet-2.kt", CodeFileName.suggest("kotlin", "class $name", 2))
        }
        assertEquals("COM10.kt", CodeFileName.suggest("kotlin", "class COM10"))
    }

    @Test
    fun unsafe_or_invisible_type_name_characters_use_safe_fallback() {
        for (name in listOf("Evil\u202Etxt", "Ab\u200Dc", "a\uFF0Fb", "a\u2215b", "\u0301Name", "COM\u00B9")) {
            assertEquals("orbit-snippet.kt", CodeFileName.suggest("kotlin", "class $name"))
        }
    }

    @Test
    fun filename_preserves_distinct_unicode_normalizations() {
        assertFalse(CodeFileName.suggest("java", "class Caf\u00E9") ==
            CodeFileName.suggest("java", "class Cafe\u0301"))
    }

}
