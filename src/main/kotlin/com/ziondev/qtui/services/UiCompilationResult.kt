package com.ziondev.qtui.services

internal enum class CompilationStatus { SUCCESS, FAILED, SKIPPED }

internal data class UiCompilationResult(val status: CompilationStatus, val detail: String = "")

internal data class CompilationSummary(val succeeded: Int, val failed: Int, val skipped: Int) {
    companion object {
        fun from(results: List<UiCompilationResult>) = CompilationSummary(
            results.count { it.status == CompilationStatus.SUCCESS },
            results.count { it.status == CompilationStatus.FAILED },
            results.count { it.status == CompilationStatus.SKIPPED }
        )
    }
}
