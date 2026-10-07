cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/service/AutoUpdateService.java
+++ src/main/java/com/saitech/pos/service/AutoUpdateService.java
@@ -21,7 +21,7 @@
 
 public class AutoUpdateService {
     private static final Logger logger = LoggerFactory.getLogger(AutoUpdateService.class);
-    private static final String UPDATE_URL = "https://credaerp.netlify.app/version.json";
+    private static final String GITHUB_API_URL = "https://api.github.com/repos/credaerp-admin/medicines-catalog/releases/latest";
     
     private final ObjectProperty<File> downloadedUpdateProperty = new SimpleObjectProperty<>(null);
     private final HttpClient httpClient;
@@ -48,7 +48,7 @@
         AppExecutor.execute(() -> {
             try {
                 HttpRequest request = HttpRequest.newBuilder()
-                        .uri(URI.create(UPDATE_URL))
+                        .uri(URI.create(GITHUB_API_URL))
+                        .header("Accept", "application/vnd.github.v3+json")
                         .timeout(Duration.ofSeconds(10))
                         .GET()
                         .build();
@@ -57,10 +57,21 @@
                 if (response.statusCode() == 200) {
                     JsonNode root = mapper.readTree(response.body());
-                    String latestVersion = root.path("version").asText();
-                    String downloadUrl = root.path("downloadUrl").asText();
+                    String latestVersion = root.path("tag_name").asText().replace("v", "");
+                    
+                    String downloadUrl = null;
+                    JsonNode assets = root.path("assets");
+                    if (assets.isArray()) {
+                        for (JsonNode asset : assets) {
+                            if (asset.path("name").asText().endsWith(".exe")) {
+                                downloadUrl = asset.path("browser_download_url").asText();
+                                break;
+                            }
+                        }
+                    }
 
-                    if (isNewerVersion(Constants.APP_VERSION, latestVersion)) {
+                    if (downloadUrl != null && isNewerVersion(Constants.APP_VERSION, latestVersion)) {
                         logger.info("New version {} found. Downloading from {}", latestVersion, downloadUrl);
                         downloadUpdate(latestVersion, downloadUrl);
                     } else {
INNER
patch src/main/java/com/saitech/pos/service/AutoUpdateService.java < patch.diff
