cat << 'INNER' > patch.diff
--- .github/workflows/release.yml
+++ .github/workflows/release.yml
@@ -151,7 +151,7 @@
           test -n "$(find dist -maxdepth 1 -name '*Intel.dmg' -print -quit)"
         
-      - name: Create GitHub Release
+      - name: Create Release in CredaERP (Private)
         uses: softprops/action-gh-release@v2
         with:
-          repository: credaerp-admin/medicines-catalog
           tag_name: ${{ github.event.inputs.tag_name || github.ref_name }}
           name: CredaERP Release ${{ github.event.inputs.tag_name || github.ref_name }}
           draft: false
@@ -161,5 +161,19 @@
             dist/CredaERP*.dmg
             dist/CredaERP*.exe
         env:
-          GITHUB_TOKEN: ${{ secrets.MEDICINES_CATALOG_PAT }}
+          GITHUB_TOKEN: ${{ secrets.GITHUB_TOKEN }}
 
+      - name: Create Release in medicines-catalog (Public)
+        uses: softprops/action-gh-release@v2
+        with:
+          repository: credaerp-admin/medicines-catalog
+          tag_name: ${{ github.event.inputs.tag_name || github.ref_name }}
+          name: CredaERP Release ${{ github.event.inputs.tag_name || github.ref_name }}
+          draft: false
+          prerelease: false
+          generate_release_notes: false
+          fail_on_unmatched_files: true
+          files: |
+            dist/CredaERP*.dmg
+            dist/CredaERP*.exe
+        env:
+          GITHUB_TOKEN: ${{ secrets.MEDICINES_CATALOG_PAT }}
INNER
patch .github/workflows/release.yml < patch.diff
