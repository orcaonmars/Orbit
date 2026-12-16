"""Exercise a real Gradle worker failure without the Android SDK or network."""

from pathlib import Path
import re
import subprocess
import sys
from tempfile import TemporaryDirectory

TRACE = Path(__file__).with_name("package_trace.gradle").resolve()
FIXTURE = r"""
import org.gradle.workers.*
abstract class Probe implements WorkAction<WorkParameters.None> {
    void execute() {
        def error = new NullPointerException("hidden message")
        error.stackTrace = [
            new StackTraceElement("com.android.fixture.Packager", "pack", "hidden.kt", 37),
            new StackTraceElement("java.util.List", "hidden:detail", "unused", 9),
            new StackTraceElement("hidden.Unrelated", "other", "hidden.kt", 8)
        ] as StackTraceElement[]
        error.addSuppressed(new IOException("hidden detail"))
        throw error
    }
}
abstract class Pack extends DefaultTask {
    @Inject abstract WorkerExecutor getWorkerExecutor()
    @TaskAction void pack() { workerExecutor.noIsolation().submit(Probe) {} }
}
tasks.register("packageDebug", Pack)
tasks.register("packageRelease") {
    doLast { throw new UnsupportedOperationException("second task") }
}
"""


def check(launcher):
    with TemporaryDirectory() as directory:
        project = Path(directory)
        (project / "settings.gradle").write_text("include ':app'")
        (project / "app").mkdir()
        (project / "app/build.gradle").write_text(FIXTURE)
        result = subprocess.run(
            [*launcher, "--offline", "--console=plain", "--continue", "--max-workers=1",
             "-p", directory, "-I", str(TRACE), ":app:packageDebug", ":app:packageRelease"],
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, timeout=120,
        )
    trace = [line for line in result.stdout.splitlines() if line.startswith("[packageDebug]")]
    if result.returncode != 1 or ":app:packageRelease FAILED" not in result.stdout:
        raise RuntimeError("The failing fixture must remain red and run both tasks")
    budget = r"\[packageDebug\] MiB: heap limit [1-9]\d*, system [1-9]\d*, free \d+"
    if not any(re.fullmatch(budget, line) for line in trace):
        raise RuntimeError("Missing the build JVM and runner memory budget")
    expected = {
        "[packageDebug] cause: java.lang.NullPointerException",
        "[packageDebug] at com.android.fixture.Packager.pack:37",
        "[packageDebug] cause: java.io.IOException",
    }
    if not expected.issubset(trace):
        raise RuntimeError("Missing the nested worker failure or its source line")
    if any("hidden" in line or "UnsupportedOperationException" in line for line in trace):
        raise RuntimeError("Diagnostics exposed a message, file name, or unrelated task")
    print("Debug packaging trace checks passed")


if __name__ == "__main__":
    check(sys.argv[1:] or ["bash", "gradlew"])
