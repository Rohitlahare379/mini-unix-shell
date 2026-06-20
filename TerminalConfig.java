import java.io.IOException;

public class TerminalConfig {
    public static void setRawMode() {
        try {
            String[] cmd = {"/bin/sh", "-c", "stty raw -echo < /dev/tty"};
            Runtime.getRuntime().exec(cmd).waitFor();
        } catch (Exception e) {
            // ignore
        }
    }

    public static void setCookedMode() {
        try {
            String[] cmd = {"/bin/sh", "-c", "stty sane < /dev/tty"};
            Runtime.getRuntime().exec(cmd).waitFor();
        } catch (Exception e) {
            // ignore
        }
    }
}
