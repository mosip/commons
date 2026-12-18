package io.mosip.kernel.pdfgenerator.util;
import com.openhtmltopdf.extend.FSUriResolver;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * OpenHTMLToPDF {@link PdfRendererBuilder} factory with TTF fonts registered.
 * <p>
 * Fonts are copied once from a classpath glob or filesystem directory into an
 * owner-restricted temp folder. Each {@link #getBuilder(String)} call returns a
 * new builder: {@code PdfRendererBuilder} is one-render, one-thread. Remote
 * HTML resources ({@code http}, {@code https}, {@code file}, {@code ftp}) are
 * rejected; only {@code data:}, {@code about:blank}, and fragment identifiers
 * are allowed.
 * </p>
 */
public class FontPdfRendererBuilder {

    private static final Logger LOGGER = LoggerFactory.getLogger(FontPdfRendererBuilder.class);

    private static final String CLASS_PATH = "classpath";

    private static final Object FONT_LOCK = new Object();

    private static volatile List<RegisteredFont> registeredFonts;

    /**
     * Allows only in-document fragments and embedded data URIs so HTML cannot
     * fetch remote or local files during render.
     */
    static final FSUriResolver RESTRICTED_URI_RESOLVER = (baseUri, uri) -> {
        if (uri == null || uri.isEmpty() || uri.startsWith("#")) {
            return uri;
        }
        String lower = uri.trim().toLowerCase(Locale.ROOT);
        if (lower.startsWith("data:") || lower.startsWith("about:blank")) {
            return uri;
        }
        LOGGER.debug("Blocked PDF HTML resource URI scheme for {}", schemeOf(uri));
        return null;
    };

    /**
     * Prevents instantiation; use {@link #getBuilder(String)}.
     */
    private FontPdfRendererBuilder() {
        // Private constructor to enforce factory use
    }

    /**
     * Returns a new builder with fonts registered. Font files are loaded on the
     * first call.
     *
     * @param ttfFilePath classpath glob (contains {@code classpath}) or filesystem directory of {@code .ttf} files
     * @return a builder for one render
     * @throws IOException if the temp font directory cannot be created
     */
    public static PdfRendererBuilder getBuilder(String ttfFilePath) throws IOException {
        List<RegisteredFont> fonts = registeredFonts;
        if (fonts == null) {
            synchronized (FONT_LOCK) {
                fonts = registeredFonts;
                if (fonts == null) {
                    fonts = loadFonts(ttfFilePath);
                    registeredFonts = fonts;
                }
            }
        }
        PdfRendererBuilder builder = new PdfRendererBuilder();
        for (RegisteredFont font : fonts) {
            builder.useFont(font.file, font.family);
        }
        builder.useUriResolver(RESTRICTED_URI_RESOLVER);
        builder.useHttpStreamImplementation(url -> null);
        return builder;
    }

    /**
     * Copies TTF files from classpath or filesystem into a temp directory.
     *
     * @param ttfFilePath classpath glob or filesystem directory
     * @return registered font files (possibly empty)
     * @throws IOException if the temp directory cannot be created
     */
    private static List<RegisteredFont> loadFonts(String ttfFilePath) throws IOException {
        File tempFontDir = createOwnerRestrictedTempDirectory("loaded-fonts");
        tempFontDir.deleteOnExit();
        List<RegisteredFont> fonts = new ArrayList<>();
        if (ttfFilePath.contains(CLASS_PATH)) {
            loadFontsFromClasspath(fonts, ttfFilePath, tempFontDir);
        } else {
            loadFontsFromExternalDirectory(fonts, ttfFilePath, tempFontDir);
        }
        return Collections.unmodifiableList(fonts);
    }

    /**
     * Loads {@code .ttf} resources matching {@code classpathTtfPath} into {@code tempFontDir}.
     *
     * @param fonts            list to append
     * @param classpathTtfPath Spring resource glob such as {@code classpath:/pdf-generator/*.ttf}
     * @param tempFontDir      directory to copy font files into
     */
    private static void loadFontsFromClasspath(List<RegisteredFont> fonts, String classpathTtfPath, File tempFontDir) {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        try {
            Resource[] resources = resolver.getResources(classpathTtfPath);
            if (resources.length == 0) {
                LOGGER.info("No fonts found in classpath at {}", classpathTtfPath);
                return;
            }
            for (Resource resource : resources) {
                try (InputStream fontStream = resource.getInputStream()) {
                    File tempFontFile = new File(tempFontDir, Objects.requireNonNull(resource.getFilename()));
                    Files.copy(fontStream, tempFontFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    LOGGER.info("Loaded font from classpath: {}", tempFontFile.getAbsolutePath());
                    fonts.add(new RegisteredFont(tempFontFile, familyName(tempFontFile)));
                }
            }
        } catch (Exception e) {
            LOGGER.error("Failed to load fonts from classpath: {}. Reason: {}", classpathTtfPath, e.getMessage());
        }
    }

    /**
     * Loads {@code .ttf} files from {@code externalTtfDir} into {@code tempFontDir}.
     *
     * @param fonts          list to append
     * @param externalTtfDir filesystem directory containing {@code .ttf} files
     * @param tempFontDir    directory to copy font files into
     */
    private static void loadFontsFromExternalDirectory(List<RegisteredFont> fonts, String externalTtfDir, File tempFontDir) {
        try {
            File fontDir = new File(externalTtfDir);
            File[] fontFiles = fontDir.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".ttf"));
            if (fontFiles == null || fontFiles.length == 0) {
                LOGGER.info("No TTF fonts found in external directory: {}", externalTtfDir);
                return;
            }
            for (File fontFile : fontFiles) {
                File tempFontFile = new File(tempFontDir, fontFile.getName());
                Files.copy(fontFile.toPath(), tempFontFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                LOGGER.info("Loaded font from external directory: {}", tempFontFile.getAbsolutePath());
                fonts.add(new RegisteredFont(tempFontFile, familyName(tempFontFile)));
            }
        } catch (Exception e) {
            LOGGER.error("Failed to load fonts from external font directory: {}. Reason: {}", externalTtfDir, e.getMessage());
        }
    }

    private static String familyName(File fontFile) {
        String name = fontFile.getName();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String schemeOf(String uri) {
        int sep = uri.indexOf(':');
        return sep > 0 ? uri.substring(0, sep) : "relative";
    }

    /**
     * Creates a directory only the process owner can read, write, or traverse.
     * POSIX systems set {@code rwx------} atomically at creation so there is no
     * window in the shared system temp directory. Other systems use a private
     * parent under the user home (not the world-writable system temp).
     *
     * @param prefix directory name prefix
     * @return owner-restricted directory
     * @throws IOException if the directory cannot be created
     */
    static File createOwnerRestrictedTempDirectory(String prefix) throws IOException {
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            FileAttribute<Set<PosixFilePermission>> ownerOnly =
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"));
            return Files.createTempDirectory(prefix, ownerOnly).toFile();
        }
        Path privateBase = Files.createDirectories(Path.of(System.getProperty("user.home"), ".mosip", "tmp"));
        File dir = Files.createDirectory(privateBase.resolve(prefix + "-" + UUID.randomUUID())).toFile();
        // NTFS does not map owner-only bits the same way as POSIX; user.home is already per-user.
        boolean ownerOnly = dir.setReadable(true, true)
                & dir.setWritable(true, true)
                & dir.setExecutable(true, true);
        if (!ownerOnly) {
            LOGGER.debug("Owner-only permission bits were not applied on {}", dir.getAbsolutePath());
        }
        return dir;
    }

    /**
     * Font file registered with OpenHTMLToPDF.
     */
    private static final class RegisteredFont {
        private final File file;
        private final String family;

        private RegisteredFont(File file, String family) {
            this.file = file;
            this.family = family;
        }
    }

}
