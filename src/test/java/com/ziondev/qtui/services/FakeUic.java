package com.ziondev.qtui.services;

import java.nio.file.Files;
import java.nio.file.Path;

/** A real subprocess used to exercise output pipes, failures and termination. */
public final class FakeUic {
    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "success":
                Files.writeString(Path.of(args[1]), "generated output");
                System.out.println("compiled");
                break;
            case "failure":
                Files.writeString(Path.of(args[1]), "partial output");
                System.err.println("Invalid UI XML at line 7");
                System.exit(7);
                break;
            case "noisy":
                System.out.print("o".repeat(100_000));
                System.err.print("e".repeat(100_000));
                System.err.println("END_OF_ERROR");
                break;
            case "hang":
                Files.writeString(Path.of(args[1]), Long.toString(ProcessHandle.current().pid()));
                Thread.sleep(60_000);
                break;
            case "tree":
                String java = Path.of(System.getProperty("java.home"), "bin",
                    System.getProperty("os.name").toLowerCase().contains("win") ? "java.exe" : "java").toString();
                new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), FakeUic.class.getName(),
                    "hang", args[1]).inheritIO().start();
                Thread.sleep(60_000);
                break;
            default:
                throw new IllegalArgumentException(args[0]);
        }
    }
}
