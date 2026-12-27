package cn.paperfly.workbench;

import org.junit.Assume;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Base64;
import java.util.UUID;

import static org.junit.Assert.*;

public final class ActivationTest {
    @Test public void rootBootstrapLoadsOnlyInstalledApkAndAvoidsShellFiles() {
        UUID request = UUID.randomUUID();
        String script = Activation.rootScriptBody(request);
        assertTrue(script.contains("[ \"$(id -u)\" = 0 ] || exit 41"));
        assertTrue(script.contains("pm path --user 0 " + BuildConfig.APPLICATION_ID));
        assertTrue(script.contains("cn.paperfly.workbench.StandaloneServer " + request));
        assertFalse(script.contains("/data/local/tmp"));
        assertFalse(script.contains("activate.sh"));
    }

    @Test public void usbCommandUsesCrossShellSafeDoubleQuoting() {
        String command = Activation.COMMAND;
        String prefix = "adb shell \"echo ";
        String suffix = " | base64 -d | sh\"";
        assertTrue(command.startsWith(prefix));
        assertTrue(command.endsWith(suffix));
        String inner = command.substring("adb shell \"".length(), command.length() - 1);
        for (char unsafe : new char[]{'"', '\'', '$', '\\', '`', '%', '!', '^', ';', '&'}) {
            assertEquals("Unexpected cross-shell metacharacter: " + unsafe, -1, inner.indexOf(unsafe));
        }
        String encoded = command.substring(prefix.length(), command.length() - suffix.length());
        assertTrue(encoded.matches("[A-Za-z0-9+/=]+"));
        assertFalse(encoded.startsWith("/"));
        String decoded = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
        assertEquals(Activation.USB_BOOTSTRAP_SCRIPT, decoded);
        assertTrue(decoded.contains("pm path " + BuildConfig.APPLICATION_ID));
        assertTrue(decoded.contains("unzip -p \"$APK\" assets/activate.sh"));
        assertFalse(decoded.contains("/data/local/tmp"));
        assertFalse(decoded.contains("/sdcard/"));
    }

    @Test public void usbCommandHandlesEdgeCasesAndPropagatesExitCodes() throws Exception {
        Assume.assumeTrue("POSIX /bin/sh required", new File("/bin/sh").canExecute());
        String inner = Activation.COMMAND.substring("adb shell \"".length(), Activation.COMMAND.length() - 1);
        Path tmp = Files.createTempDirectory("activation-cmd-test");
        try {
            Path bin = Files.createDirectory(tmp.resolve("bin"));
            // Provide a portable base64 -d shim that enforces the Android toybox -d flag.
            writeExecutable(bin.resolve("base64"), "#!/bin/sh\n"
                    + "[ \"$1\" = \"-d\" ] || exit 98\n"
                    + "B64=/usr/bin/base64; [ -x \"$B64\" ] || B64=/bin/base64\n"
                    + "if \"$B64\" -d </dev/null >/dev/null 2>&1; then exec \"$B64\" -d; fi\n"
                    + "exec \"$B64\" -D\n");

            Path apkDir = Files.createDirectory(tmp.resolve("apk dir"));
            Path realApk = apkDir.resolve("base.apk");
            Files.write(realApk, new byte[0]);
            Path sentinel = tmp.resolve("partial-ran");

            // 1. Warning line containing "package:", CR line endings, split APK, spaces in path.
            writeExecutable(bin.resolve("pm"), "#!/bin/sh\n"
                    + "[ \"$1\" = \"path\" ] && [ \"$2\" = \"" + BuildConfig.APPLICATION_ID + "\" ] || exit 97\n"
                    + "printf 'WARNING: package:/wrong/path.apk\\r\\n'\n"
                    + "printf 'package:%s\\r\\n' '" + realApk + "'\n"
                    + "printf 'package:/wrong/split.apk\\r\\n'\n");
            writeExecutable(bin.resolve("unzip"), "#!/bin/sh\n"
                    + "[ \"$1\" = \"-p\" ] && [ \"$2\" = '" + realApk + "' ] && [ \"$3\" = \"assets/activate.sh\" ] || exit 2\n"
                    + "printf '#!/bin/sh\\necho ACTIVATED_OK\\n'\n");
            ProcessResult ok = runShell(bin, inner);
            assertEquals("stderr=" + ok.stderr, 0, ok.exitCode);
            assertEquals("ACTIVATED_OK", ok.stdout.trim());

            // 1b. Host shell end-to-end via bash/zsh with mock adb.
            writeExecutable(bin.resolve("adb"), "#!/bin/sh\n"
                    + "[ \"$1\" = \"shell\" ] || exit 99\n"
                    + "shift\n"
                    + "exec /bin/sh -c \"$*\"\n");
            for (String hostShell : new String[]{"/bin/bash", "/bin/zsh"}) {
                if (new File(hostShell).canExecute()) {
                    ProcessResult hostRun = runWithShell(hostShell, bin, Activation.COMMAND);
                    assertEquals(hostShell + " stderr=" + hostRun.stderr, 0, hostRun.exitCode);
                    assertEquals("ACTIVATED_OK", hostRun.stdout.trim());
                }
            }

            // 1c. pm output without trailing newline still resolves APK.
            writeExecutable(bin.resolve("pm"), "#!/bin/sh\nprintf 'package:%s' '" + realApk + "'\n");
            ProcessResult noNewline = runShell(bin, inner);
            assertEquals("stderr=" + noNewline.stderr, 0, noNewline.exitCode);
            assertEquals("ACTIVATED_OK", noNewline.stdout.trim());

            // 2. App not installed (empty pm output).
            writeExecutable(bin.resolve("pm"), "#!/bin/sh\nexit 0\n");
            assertEquals(1, runShell(bin, inner).exitCode);

            // Restore valid pm output for unzip failure cases.
            writeExecutable(bin.resolve("pm"), "#!/bin/sh\nprintf 'package:%s\\n' '" + realApk + "'\n");

            // 3. Missing asset (unzip fails with non-zero).
            writeExecutable(bin.resolve("unzip"), "#!/bin/sh\nexit 11\n");
            assertEquals(1, runShell(bin, inner).exitCode);

            // 4. Empty script (unzip succeeds with 0 bytes).
            writeExecutable(bin.resolve("unzip"), "#!/bin/sh\nexit 0\n");
            assertEquals(1, runShell(bin, inner).exitCode);

            // 5. Partial output before unzip failure must NOT execute partial script.
            writeExecutable(bin.resolve("unzip"), "#!/bin/sh\n"
                    + "printf 'touch \"%s\"\\n' '" + sentinel + "'\n"
                    + "exit 3\n");
            assertEquals(1, runShell(bin, inner).exitCode);
            assertFalse("Partial script must not execute when unzip fails", Files.exists(sentinel));

            // 6. Script exit codes 41, 42, 43 propagate unchanged.
            for (int code : new int[]{41, 42, 43}) {
                writeExecutable(bin.resolve("unzip"), "#!/bin/sh\nprintf 'exit %d\\n'\n".replace("%d", String.valueOf(code)));
                assertEquals("Expected exit code " + code, code, runShell(bin, inner).exitCode);
            }

            // 7. Truncated base64 decode output must NOT execute partial commands and must exit non-zero.
            Path decodeSentinel = tmp.resolve("partial-decode-ran");
            writeExecutable(bin.resolve("pm"), "#!/bin/sh\ntouch '" + decodeSentinel + "'\nprintf 'package:%s\\n' '" + realApk + "'\n");
            writeExecutable(bin.resolve("base64"), "#!/bin/sh\n"
                    + "B64=/usr/bin/base64; [ -x \"$B64\" ] || B64=/bin/base64\n"
                    + "if \"$B64\" -d </dev/null >/dev/null 2>&1; then \"$B64\" -d | head -n 14; else \"$B64\" -D | head -n 14; fi\n"
                    + "exit 98\n");
            ProcessResult truncated = runShell(bin, inner);
            assertNotEquals("Truncated decode must fail", 0, truncated.exitCode);
            assertFalse("Truncated decode must not invoke pm or execute partial script", Files.exists(decodeSentinel));
        } finally {
            deleteRecursively(tmp);
        }
    }

    private static void writeExecutable(Path file, String content) throws IOException {
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        assertTrue(file.toFile().setExecutable(true));
    }

    private static ProcessResult runShell(Path binDir, String script) throws Exception {
        return runWithShell("/bin/sh", binDir, script);
    }

    private static ProcessResult runWithShell(String shell, Path binDir, String script) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(shell, "-c", script);
        String systemPath = pb.environment().getOrDefault("PATH", "/usr/bin:/bin");
        pb.environment().put("PATH", binDir.toAbsolutePath() + File.pathSeparator + systemPath);
        Process process = pb.start();
        String stdout = readAll(process.getInputStream());
        String stderr = readAll(process.getErrorStream());
        int code = process.waitFor();
        return new ProcessResult(code, stdout, stderr);
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        for (int n; (n = in.read(buf)) != -1; ) out.write(buf, 0, n);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (java.util.stream.Stream<Path> walk = Files.walk(root)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try { Files.deleteIfExists(path); } catch (IOException ignored) {}
            });
        }
    }

    private static final class ProcessResult {
        final int exitCode;
        final String stdout;
        final String stderr;
        ProcessResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    @Test public void localPowerShellCommandUsesSameQuotedPayload(){
        assertTrue(Activation.WINDOWS_COMMAND.startsWith(".\\adb.exe shell \"echo "));
        assertEquals(Activation.COMMAND.substring(3), Activation.WINDOWS_COMMAND.substring(".\\adb.exe".length()));
    }

    @Test public void usbScriptChecksShellIdentityBeforeTouchingShellFiles() throws Exception {
        String script = new String(Files.readAllBytes(Paths.get("src/main/assets/activate.sh")), StandardCharsets.UTF_8);
        int shellCheck = script.indexOf("[ \"$(id -u)\" = 2000 ]");
        assertTrue(shellCheck >= 0 && shellCheck < script.indexOf("/data/local/tmp/"));
        assertTrue(script.contains("exit 41"));
        assertTrue(script.contains("exit 42"));
        assertTrue(script.contains("exit 43"));
        assertTrue(script.contains("cmd package path " + BuildConfig.APPLICATION_ID));
        assertTrue(script.contains("paperfly-workbench-server.pid"));
        assertTrue(script.contains("paperfly_workbench_server*"));
    }
}
