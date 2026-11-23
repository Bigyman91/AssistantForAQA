package ru.negorkin.uicoverage.selenide.dom;

import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WrapsDriver;
import org.openqa.selenium.chromium.HasCdp;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ru.negorkin.uicoverage.core.model.PageKey;
import ru.negorkin.uicoverage.core.model.PageScreenshot;
import ru.negorkin.uicoverage.selenide.engine.SelectorEngine;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;

/**
 * Page screenshots for the visual report, stored as JPEG in {@code <output-dir>/screenshots/}.
 *
 * <p>Chromium: the whole document via CDP ({@code Page.captureScreenshot}, capped at {@code maxHeight});
 * other browsers: the viewport. Sizes are in CSS pixels — the same unit as element rects — so the
 * report can overlay boxes regardless of the device pixel ratio.</p>
 */
public class PageScreenshotTaker {

    private static final Logger LOG = LoggerFactory.getLogger(PageScreenshotTaker.class);

    private final Path dir;
    private final int maxHeight;
    private final int quality;   // 1..100

    public PageScreenshotTaker(Path dir, int maxHeight, int quality) {
        this.dir = dir;
        this.maxHeight = maxHeight > 0 ? maxHeight : 8000;
        this.quality = Math.max(1, Math.min(100, quality));
    }

    public Optional<PageScreenshot> take(WebDriver driver, PageKey page, SelectorEngine engine) {
        try {
            SelectorEngine.PageSize size = engine.pageSize(driver);
            if (size.inFrame()) return Optional.empty();   // the driver is inside a frame: not the page
            HasCdp cdp = cdp(driver);
            byte[] jpeg;
            int width, height;
            boolean full;
            if (cdp != null && size.width() > 0 && size.height() > 0) {
                width = size.width();
                height = Math.min(size.height(), maxHeight);
                Map<String, Object> res = cdp.executeCdpCommand("Page.captureScreenshot", Map.of(
                        "format", "jpeg", "quality", quality, "captureBeyondViewport", true,
                        "clip", Map.of("x", 0, "y", 0, "width", width, "height", height, "scale", 1)));
                jpeg = Base64.getDecoder().decode(String.valueOf(res.get("data")));
                full = true;
            } else if (driver instanceof TakesScreenshot ts) {
                width = size.viewportWidth();
                height = size.viewportHeight();
                jpeg = toJpeg(ts.getScreenshotAs(OutputType.BYTES));
                full = false;
            } else {
                return Optional.empty();
            }
            String file = fileName(page);
            Files.createDirectories(dir);
            Path tmp = dir.resolve(file + ".tmp");
            Files.write(tmp, jpeg);
            Files.move(tmp, dir.resolve(file), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return Optional.of(new PageScreenshot(file, width, height, full));
        } catch (Exception e) {
            LOG.debug("[UiCoverage] Screenshot of {} failed: {}", page, e.toString());
            return Optional.empty();
        }
    }

    /** {@code /orders/{id}} → {@code orders_id-1a2b3c.jpg} (readable + collision-free). */
    static String fileName(PageKey page) {
        String t = page.getTemplate();
        String slug = t.replaceAll("[^A-Za-z0-9]+", "_").replaceAll("^_+|_+$", "");
        if (slug.isEmpty()) slug = "root";
        if (slug.length() > 60) slug = slug.substring(0, 60);
        return slug + "-" + Integer.toHexString(t.hashCode()) + ".jpg";
    }

    private static HasCdp cdp(WebDriver driver) {
        if (driver instanceof HasCdp c) return c;
        if (driver instanceof WrapsDriver w && w.getWrappedDriver() instanceof HasCdp c) return c;
        return null;
    }

    private byte[] toJpeg(byte[] png) throws IOException {
        BufferedImage src = ImageIO.read(new ByteArrayInputStream(png));
        BufferedImage rgb = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        rgb.getGraphics().drawImage(src, 0, 0, null);
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(quality / 100f);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(ios);
            writer.write(null, new IIOImage(rgb, null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }
}
