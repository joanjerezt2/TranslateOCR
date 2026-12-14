package org.apertium.grammar;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ExternalProcess implements AutoCloseable {

    private Process process;
    private DataInputStream stdout;
    private OutputStream stdin;

    public void start(String cmdline) {
        try {
            List<String> args = parseCommandLine(cmdline);
            ProcessBuilder pb = new ProcessBuilder(args);
            // En la versión Windows original, stderr y stdout van al mismo pipe:
            pb.redirectErrorStream(true);

            this.process = pb.start();
            this.stdout = new DataInputStream(process.getInputStream());
            this.stdin = process.getOutputStream();
        } catch (IOException e) {
            throw new RuntimeException("Process could not start!\nCmdline: " + cmdline, e);
        }
    }

    public void read(byte[] buffer, int offset, int count) {
        try {
            // readFully garantiza leer exactamente 'count' bytes o lanzar excepción,
            // replicando el comportamiento de ReadFile/fread en C++
            stdout.readFully(buffer, offset, count);
        } catch (IOException e) {
            throw new RuntimeException("Process.read(byte[], int)", e);
        }
    }

    public void write(byte[] buffer, int offset, int length) {
        try {
            stdin.write(buffer, offset, length);
        } catch (IOException e) {
            throw new RuntimeException("Process.write(byte[], int)", e);
        }
    }

    public void flush() {
        try {
            if (stdin != null) {
                stdin.flush();
            }
        } catch (IOException e) {
            throw new RuntimeException("Process.flush()", e);
        }
    }

    @Override
    public void close() {
        try {
            if (stdin != null) stdin.close();
            if (stdout != null) stdout.close();
        } catch (IOException ignored) {
        }
        if (process != null) {
            process.destroy(); // En Java 8+ usa destroyForcibly() si necesitas asegurar el cierre
        }
    }

    // Divide una línea de comandos respetando argumentos entre comillas
    private static List<String> parseCommandLine(String cmdline) {
        List<String> list = new ArrayList<>();
        Matcher m = Pattern.compile("([^\"]\\S*|\".+?\")\\s*").matcher(cmdline);
        while (m.find()) {
            list.add(m.group(1).replace("\"", ""));
        }
        return list;
    }
}

