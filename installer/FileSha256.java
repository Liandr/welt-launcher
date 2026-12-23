import java.io.FileInputStream;
import java.security.MessageDigest;

public final class FileSha256 {
    public static void main(String[] paths) throws Exception {
        if (paths.length == 0) throw new IllegalArgumentException("Expected a file path");
        for (String path : paths) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (FileInputStream input = new FileInputStream(path)) {
                byte[] buffer = new byte[32768];
                for (int n; (n = input.read(buffer)) != -1;) digest.update(buffer, 0, n);
            }
            StringBuilder output = new StringBuilder(64);
            for (byte b : digest.digest()) {
                output.append(Character.forDigit((b >>> 4) & 15, 16));
                output.append(Character.forDigit(b & 15, 16));
            }
            System.out.println(output + "  " + path);
        }
    }
}
