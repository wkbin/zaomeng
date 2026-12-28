package top.wkbin.zaomeng.app.shared

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ResPromptSourceTest {
    private val source = ResPromptSource(env = { null })

    /**
     * 注意：本测试放在 jvmTest（桌面路径）——CMP 的 Android host test 是纯 JVM
     * 单测，没有 Context/AssetManager，读不到打包进 assets 的 composeResources；
     * 桌面端资源打进 jar 可直接读取。Android 端由真机/桌面端实际运行覆盖。
     */
    @Test
    fun readsPackagedYamlPrompt() {
        val director = source.read("dialogue/director.yaml")
        assertNotNull(director, "dialogue/director.yaml 应打包进 composeResources")
        assertTrue(director.first.isNotBlank())
    }

    @Test
    fun readsPackagedDistillMarkdown() {
        // 此前 JVM 端从仓库根 prompts/ 读不到 distill md，统一到 Res 后必须可读
        val schema = source.read("distill/output_schema.md")
        assertNotNull(schema, "distill/output_schema.md 应打包进 composeResources")
        assertTrue(schema.first.isNotBlank())
    }

    @Test
    fun readsPackagedProfileRepairPrompt() {
        val repair = source.read("distill/profile_repair.md")
        assertNotNull(repair, "distill/profile_repair.md 应打包进 Desktop composeResources")
        assertTrue(repair.first.contains("\"changes\""))
    }

    @Test
    fun missingPromptReturnsNull() {
        assertNull(source.read("dialogue/not-exist.yaml"))
    }

    @Test
    fun allPromptsStayInSyncAcrossSourceAndroidAssetsAndComposeResources() {
        val repoRoot = generateSequence(File(System.getProperty("user.dir")).canonicalFile) { it.parentFile }
            .firstOrNull { File(it, "prompts").isDirectory && File(it, "kmp").isDirectory }
            ?: return
        val promptsRoot = File(repoRoot, "prompts")
        val androidAssetsRoot = File(repoRoot, "kmp/server/src/androidMain/assets")
        val composePromptsRoot = File(repoRoot, "kmp/app/shared/src/commonMain/composeResources/files/prompts")

        val sourceFiles = promptsRoot.walkTopDown()
            .filter { it.isFile && it.extension in setOf("yaml", "md") && it.name !in setOf("AGENTS.md", "README.md") }
            .map { it.relativeTo(promptsRoot).invariantSeparatorsPath }
            .sorted()
            .toList()
        assertTrue(sourceFiles.isNotEmpty(), "prompts/ 应包含内置提示词文件")

        fun File.readNormalized(): String = readText().replace("\r\n", "\n")

        for (rel in sourceFiles) {
            val expected = File(promptsRoot, rel).readNormalized()
            val androidFile = File(androidAssetsRoot, rel)
            val composeFile = File(composePromptsRoot, rel)
            assertTrue(androidFile.isFile, "Android assets 缺少提示词: $rel")
            assertTrue(composeFile.isFile, "composeResources 缺少提示词: $rel")
            assertEquals(expected, androidFile.readNormalized(), "Android assets 提示词未同步: $rel")
            assertEquals(expected, composeFile.readNormalized(), "composeResources 提示词未同步: $rel")
            val packaged = assertNotNull(source.read(rel), "ResPromptSource 无法读取打包提示词: $rel")
            assertEquals(expected, packaged.first.replace("\r\n", "\n"), "打包进 jar 的提示词内容不一致: $rel")
        }
    }
}
