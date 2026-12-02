package za.co.neroland.gradle

import org.gradle.api.GradleException
import java.io.File

// Python helpers for the on-demand asset tasks (syncModels, genAssets, and any repo-local task that wants them).
// Python is auto-detected (-PpythonCmd, python/py/python3, then the pyenv shim and binary).

val isWindows: Boolean = System.getProperty("os.name").lowercase().contains("win")

/** PYENV_ROOT / PYENV, else the pyenv-win or ~/.pyenv default. */
fun pyenvRoot(): String? {
    var root = System.getenv("PYENV_ROOT").takeUnless { it.isNullOrEmpty() } ?: System.getenv("PYENV")
    if (root.isNullOrEmpty() && !System.getenv("USERPROFILE").isNullOrEmpty()) {
        root = System.getenv("USERPROFILE") + "\\.pyenv\\pyenv-win"
    }
    if (root.isNullOrEmpty() && !System.getenv("HOME").isNullOrEmpty()) {
        root = System.getenv("HOME") + "/.pyenv"
    }
    return root
}

data class ProcResult(val exit: Int, val out: String, val err: String)

/** Runs a command in `dir`, draining stdout/stderr (so a chatty child never blocks), and waits for it. */
fun runCommand(command: List<String>, dir: File): ProcResult {
    val full = if (isWindows) listOf("cmd", "/c") + command else command
    val proc = ProcessBuilder(full).directory(dir).start()
    var err = ""
    val errReader = Thread { err = proc.errorStream.bufferedReader().readText() }
    errReader.start()
    val out = proc.inputStream.bufferedReader().readText()
    errReader.join()
    return ProcResult(proc.waitFor(), out, err)
}

/** The Python commands to try, in order: -PpythonCmd, python/py/python3, then the pyenv shim and binary. */
fun pythonCandidates(pythonOverride: String?, pyenv: String?): List<List<String>> {
    val candidates = mutableListOf<List<String>>()
    if (!pythonOverride.isNullOrEmpty()) {
        candidates += listOf(pythonOverride)
    }
    candidates += listOf(listOf("python"), listOf("py"), listOf("python3"))
    if (!pyenv.isNullOrEmpty()) {
        val r = pyenv.replace(Regex("""[\\/]+$"""), "")
        candidates += listOf(r + (if (isWindows) "\\shims\\python.bat" else "/shims/python"))
        candidates += listOf(r + (if (isWindows) "\\bin\\python.exe" else "/bin/python"))
    }
    return candidates
}

/** The first candidate whose `--version` exits 0, or null. */
fun findPython(candidates: List<List<String>>, repoRoot: File): List<String>? {
    for (c in candidates) {
        try {
            if (runCommand(c + "--version", repoRoot).exit == 0) {
                return c
            }
        } catch (ignored: Exception) {
        }
    }
    return null
}

/** Runs one repo Python tool, echoing its stdout and failing the build (with its stderr) on a non-zero exit. */
fun runPythonTool(python: List<String>, args: List<String>, repoRoot: File, label: String) {
    val proc = runCommand(python + args, repoRoot)
    if (proc.out.isNotEmpty()) {
        println(proc.out.trim())
    }
    if (proc.exit != 0) {
        throw GradleException("$label failed (exit ${proc.exit}):\n${proc.err}")
    }
}

/** Splits a space-separated `-P` argument list. */
fun argList(raw: String): List<String> = raw.split(' ').filter { it.isNotEmpty() }
