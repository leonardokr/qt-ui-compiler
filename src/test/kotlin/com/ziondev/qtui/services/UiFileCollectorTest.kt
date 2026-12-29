package com.ziondev.qtui.services

import com.intellij.openapi.vfs.VFileProperty
import com.intellij.openapi.vfs.VirtualFile
import com.ziondev.qtui.utils.UiFileDetector
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Path

class UiFileCollectorTest {
    @Test
    fun `collects matching files recursively and deduplicates overlapping roots`() {
        val first = file("/project/first.ui")
        val second = file("/project/forms/second.ui")
        val directory = directory("/project/forms", second, file("/project/forms/readme.txt"))
        val root = directory("/project", first, directory)
        val result = UiFileCollector.collect(listOf(root, directory, first), { UiFileDetector.matches(it, "*.ui") }, { false })
        assertThat(result).containsExactly(first, second)
    }

    @Test
    fun `skips excluded directories invalid files and symbolic directory loops`() {
        val kept = file("/project/kept.ui")
        val excluded = directory("/project/.venv", file("/project/.venv/binding.ui"))
        val invalid = file("/project/deleted.ui")
        every { invalid.isValid } returns false
        val loop = directory("/project/link", kept)
        every { loop.`is`(VFileProperty.SYMLINK) } returns true
        val root = directory("/project", kept, excluded, invalid, loop)
        assertThat(UiFileCollector.collect(listOf(root), { true }, { it.path == excluded.path })).containsExactly(kept)
    }

    @Test
    fun `output collisions and destinations pointing at inputs are blocked`() {
        val inputs = listOf(Path.of("first.ui"), Path.of("second.ui"))
        val output = Path.of("shared.py")
        assertThat(UiFileCollector.conflictingOutputs(inputs, listOf(output, output))).containsExactly(output)
        assertThat(UiFileCollector.conflictingOutputs(inputs, listOf(inputs[1], Path.of("other.py"))))
            .containsExactly(inputs[1])
        assertThat(UiFileCollector.conflictingOutputs(inputs, listOf(Path.of("first.py"), Path.of("second.py")))).isEmpty()
    }

    @Test
    fun `summary distinguishes successes failures and superseded files`() {
        val summary = CompilationSummary.from(listOf(
            UiCompilationResult(CompilationStatus.SUCCESS), UiCompilationResult(CompilationStatus.FAILED),
            UiCompilationResult(CompilationStatus.SUCCESS), UiCompilationResult(CompilationStatus.SKIPPED)
        ))
        assertThat(summary).isEqualTo(CompilationSummary(2, 1, 1))
    }

    private fun file(path: String): VirtualFile = mockk(relaxed = true) {
        every { this@mockk.path } returns path
        every { name } returns path.substringAfterLast('/')
        every { extension } returns path.substringAfterLast('.')
        every { isValid } returns true
        every { isDirectory } returns false
    }

    private fun directory(path: String, vararg children: VirtualFile): VirtualFile = file(path).also {
        every { it.isDirectory } returns true
        every { it.children } returns children.toList().toTypedArray()
        every { it.`is`(VFileProperty.SYMLINK) } returns false
    }
}
