package com.saitech.pos.util;

import com.saitech.pos.model.ProductProfile;
import javafx.scene.image.Image;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.util.Locale;

/** Resolves the packaged product branding.
 *
 * Tenant-uploaded logos are intentionally not supported yet.  Keep the
 * database/upload code available for a future feature, but do not resolve a
 * stored custom path at runtime: old/stale paths must never affect startup.
 */
public final class BrandingLogoService {
    private BrandingLogoService() {}
    public static String effectiveLogoLocation() {
        return defaultLogoLocation();
    }

    /** Returns the packaged logo for the active product/vertical. */
    public static String defaultLogoLocation() {
        ProductProfile p=FeatureFlags.getProductProfile();
        // A generic CREDERP profile still receives vertical-specific packaged
        // branding until the client uploads a custom logo.
        if (p == null || p == ProductProfile.CREDERP) {
            p = FeatureFlags.isPharmacy() ? ProductProfile.CREDARX : ProductProfile.CREDARetail;
        }
        return "/images/"+(p==null?ProductProfile.CREDERP.getLogoResource():p.getLogoResource());
    }

    /** Returns the packaged square application icon for OS window and taskbar. */
    public static String effectiveAppIconLocation() {
        ProductProfile p = FeatureFlags.getProductProfile();
        if (p == null || p == ProductProfile.CREDERP) {
            p = FeatureFlags.isPharmacy() ? ProductProfile.CREDARX : ProductProfile.CREDARetail;
        }
        return "/images/" + (p == null ? "credaerp_icon.png" : p.getIconAsset() + ".png");
    }

    /**
     * Loads either a packaged classpath logo or a tenant-owned file logo.
     * Keeping this in one place prevents the settings preview and application
     * screens from handling the two URI types differently.
     */
    public static Image loadImage(String location, double requestedWidth, double requestedHeight) {
        if (location == null || location.isBlank()) return null;
        try {
            if (location.startsWith("/")) {
                java.net.URL resource = BrandingLogoService.class.getResource(location);
                if (resource == null) return null;
                return new Image(resource.toExternalForm(), requestedWidth, requestedHeight, true, true, false);
            }
            Path file = Path.of(location);
            if (!Files.isRegularFile(file)) return null;
            Image image = new Image(file.toUri().toString(), requestedWidth, requestedHeight, true, true, false);
            if (!image.isError()) return image;

            // Some camera-generated JPEGs contain EXIF/metadata combinations
            // that the URI decoder rejects on certain JavaFX runtimes. Decode
            // from a stream as a compatible fallback before rejecting the logo.
            try (InputStream input = Files.newInputStream(file)) {
                Image streamImage = new Image(input, requestedWidth, requestedHeight, true, true);
                return streamImage.isError() ? null : streamImage;
            }
        } catch (IOException | RuntimeException ex) {
            return null;
        }
    }
    public static Path copyUploadedLogo(Path source) throws IOException {
        if(source==null||!Files.isRegularFile(source))throw new IOException("Logo file does not exist");
        String name=source.getFileName().toString().toLowerCase(Locale.ROOT);
        if(!(name.endsWith(".png")||name.endsWith(".jpg")||name.endsWith(".jpeg")))throw new IOException("Logo must be PNG or JPEG");
        if(Files.size(source)>5*1024*1024)throw new IOException("Logo must be smaller than 5 MB");
        Path dir=Path.of(Constants.getAppHome(),"branding","tenant-"+TenantContext.getCurrentTenantId());Files.createDirectories(dir);
        String ext=name.endsWith(".png")?".png": ".jpg"; Path target=dir.resolve("custom-logo"+ext);Files.copy(source,target,StandardCopyOption.REPLACE_EXISTING);return target;
    }
}
