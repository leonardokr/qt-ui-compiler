package com.ziondev.qtui.utils

import java.nio.file.Path
import java.nio.file.Paths

object PathResolver {
    fun resolve(path: String, projectPath: String?, useRelative: Boolean): Path {
        val candidate = Paths.get(path)
        return if (useRelative && projectPath != null) {
            Paths.get(projectPath).resolve(candidate).toAbsolutePath().normalize()
        } else {
            candidate.normalize()
        }
    }
}
