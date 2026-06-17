import java.io.IOException;
import java.util.Arrays;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");
            String input = scanner.nextLine();

            if (input.equals("exit")) {
                break;
            } else if (input.startsWith("echo ")) {
                System.out.println(input.substring(5));
            } else if (input.startsWith("type ")) {
                String name = input.substring(5);

                if (name.equals("echo") || name.equals("exit") || name.equals("type")) {
                    System.out.println(name + " is a shell builtin");
                } else {
                    System.out.println(name + ": not found");
                }
            } else if (!input.isEmpty()) {
                // Execute external command
                String[] parts = input.split(" ");
                ProcessBuilder pb = new ProcessBuilder(parts);
                pb.inheritIO();

                try {
                    Process p = pb.start();
                    p.waitFor();
                } catch (IOException e) {
                    System.out.println(input + ": command not found");
                }
            }
        }
    }
}