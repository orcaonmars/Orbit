import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;

/** Compare decoded pixels, not PNG metadata or compression. Never update a reference during verification. */
class VerifyScreenGoldens {
    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Pass the reference folder and the render folder");
        List<String> failures = new ArrayList<>();
        int passed = 0;
        for (String screen : List.of("empty", "reply", "first-run", "settings", "models", "fleet"))
            for (String theme : List.of("dark", "light"))
                for (String scale : List.of("100", "130")) {
                    String name = screen + "-" + theme + "-" + scale + ".png";
                    Path baseline = Path.of(args[0], name), rendered = Path.of(args[1], name);
                    if (!Files.isRegularFile(baseline) || !Files.isRegularFile(rendered)) {
                        failures.add(name + ": missing " + (!Files.isRegularFile(baseline) ? "reference" : "render"));
                        continue;
                    }
                    BufferedImage expected = ImageIO.read(baseline.toFile()), actual = ImageIO.read(rendered.toFile());
                    if (expected == null || actual == null) throw new IllegalArgumentException(name + ": invalid PNG");
                    int w = expected.getWidth(), h = expected.getHeight();
                    if (w != actual.getWidth() || h != actual.getHeight()) {
                        failures.add(name + ": dimensions changed"); continue;
                    }
                    int[] a = expected.getRGB(0, 0, w, h, null, 0, w);
                    int[] b = actual.getRGB(0, 0, w, h, null, 0, w);
                    int first = Arrays.mismatch(a, b);
                    if (first == -1) passed++;
                    else failures.add(name + ": first changed pixel at " + (first % w) + "," + (first / w));
                }
        System.out.println(passed + "/24 screenshots match");
        if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
    }
}
