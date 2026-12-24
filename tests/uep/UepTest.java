import java.io.BufferedReader;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Collections;

/** Runs code of the boot image, of the JIT and of a native library, and prints where the code comes from. */
public class UepTest {
    static native int compute(int x);
    static native int address();

    static int hot(int x) {
        return x * 31 + (x >>> 3);
    }

    public static void main(String[] arguments) throws Exception {
        System.load(arguments[0]);
        System.out.println("native result " + compute(20));

        int hash = 0;
        for (int i = 0; i < 200000; i++) hash = hot(hash + i);
        Thread.sleep(3000);
        for (int i = 0; i < 200000; i++) hash = hot(hash + i);
        System.out.println("java result " + hash);

        ArrayList<Integer> numbers = new ArrayList<>();
        for (int i = 0; i < 1000; i++) numbers.add((i * 7919) % 1000);
        Collections.sort(numbers);
        System.out.println("boot result " + numbers.get(500));

        long code = address() & 0xffffffffL;
        String bootCode = "copy";
        try (BufferedReader maps = new BufferedReader(new FileReader("/proc/self/maps"))) {
            for (String line; (line = maps.readLine()) != null; ) {
                String[] fields = line.trim().split("\\s+");
                String path = fields.length > 5 ? fields[5] : "";
                String[] range = fields[0].split("-");
                if (Long.parseLong(range[0], 16) <= code && code < Long.parseLong(range[1], 16))
                    System.out.println("native code " + fields[1] + " " + (path.endsWith("/libcode.so") ? "file" : "copy"));
                if (path.endsWith("/boot.oat") && fields[1].contains("x")) bootCode = "file";
            }
        }
        System.out.println("boot code " + bootCode);
    }
}
