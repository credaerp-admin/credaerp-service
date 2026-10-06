#!/bin/bash
set -e

# Change to the project root directory (parent of the script's directory)
cd "$(dirname "$0")/.."

# Configuration
APP_NAME="CredaERP"
MAIN_CLASS="com.saitech.pos.Launcher"
# Modules identified by jdeps plus desktop/security extensions for JavaFX/Postgres/HTTPS
MODULES="java.base,java.management,java.naming,java.net.http,java.prefs,java.scripting,java.security.jgss,java.security.sasl,java.sql,jdk.jfr,jdk.unsupported,jdk.unsupported.desktop,java.desktop,java.logging,jdk.crypto.ec,java.xml"
OUTPUT_DIR="packaging/output/mac"
POSTGRES_DIR="${POSTGRES_DIR:-packaging/postgres/macos/pgsql}"

echo "=== Building CredaERP for macOS ==="

# Ensure JAVA_HOME is set
if [ -z "$JAVA_HOME" ]; then
    # Auto-detect on macOS; the release runtime is built with Java 25.
    if /usr/libexec/java_home -v 25 &>/dev/null; then
        export JAVA_HOME=$(/usr/libexec/java_home -v 25)
    else
        echo "ERROR: JDK 25 is required and could not be auto-detected."
        exit 1
    fi
    echo "Auto-detected JAVA_HOME: $JAVA_HOME"
fi

JAVA_MAJOR="$($JAVA_HOME/bin/java -version 2>&1 | sed -n 's/.*version "\([0-9][0-9]*\).*/\1/p' | head -n 1)"
if [ "$JAVA_MAJOR" != "25" ]; then
    echo "ERROR: JDK 25 is required for packaging; found Java ${JAVA_MAJOR:-unknown} at $JAVA_HOME."
    exit 1
fi

PROJECT_VERSION="$(mvn help:evaluate -Dexpression=project.version -q -DforceStdout)"
APP_VERSION="${APP_VERSION:-$PROJECT_VERSION}"
FAT_JAR="${FAT_JAR:-pos-${PROJECT_VERSION}.jar}"

if [ ! -x "$POSTGRES_DIR/bin/pg_ctl" ]; then
    echo "ERROR: Bundled PostgreSQL was not found at $POSTGRES_DIR."
    echo "Install PostgreSQL 17 for this macOS architecture and copy it into that directory before packaging."
    exit 1
fi

# Homebrew's PostgreSQL binaries normally contain absolute references to the
# runner's Cellar (for example /opt/homebrew/Cellar/.../libpq.5.dylib).
# Those paths do not exist on a customer's Mac.  Stage a dereferenced copy,
# then make every non-system Mach-O dependency resolve inside the app bundle.
prepare_macos_postgres_bundle() {
    # Preserve the directory name expected by PostgresManager:
    # {app}/pgsql/bin/{pg_ctl,initdb}.
    local staged_dir="$OUTPUT_DIR/pgsql"
    rm -rf "$staged_dir"
    mkdir -p "$staged_dir"
    rsync -aL "$POSTGRES_DIR/" "$staged_dir/"

    if ! command -v install_name_tool >/dev/null 2>&1 || \
       ! command -v otool >/dev/null 2>&1 || \
       ! command -v file >/dev/null 2>&1; then
        echo "ERROR: macOS install_name_tool, otool, and file are required to bundle PostgreSQL."
        exit 1
    fi

    local macho dep dep_name target dependency_source search_root
    local macho_rel target_rel current_dir new_dep current_id new_id
    local dep_path
    local pass copied_external
    # A PostgreSQL formula can link to Homebrew dependencies such as ICU or
    # OpenSSL. Copy and rewrite those dependencies too, then rescan so their
    # own non-system dependencies are included in the bundle.
    for pass in 1 2 3 4 5 6 7 8 9 10; do
        copied_external=0
        while IFS= read -r -d '' macho; do
            if ! file -b "$macho" | grep -q 'Mach-O'; then
                continue
            fi

            macho_rel="${macho#"$staged_dir/"}"
            # PostgreSQL's pgxs tree contains regression-test executables and
            # build helpers. They are not shipped runtime tools.
            case "$macho_rel" in
                lib/postgresql/pgxs/*)
                    continue
                    ;;
            esac

            # A dylib can retain the absolute Homebrew path as its own
            # LC_ID_DYLIB even after all consumers are rewritten. Give every
            # bundled dylib a loader-relative install ID as well.
            case "$macho_rel" in
                lib/*.dylib|lib/postgresql/*.dylib)
                    if file -b "$macho" | grep -q 'dynamically linked shared library'; then
                        new_id="@loader_path/$(basename "$macho")"
                        current_id="$(otool -D "$macho" 2>/dev/null | sed -n '2p')"
                        if [ "$current_id" != "$new_id" ]; then
                            install_name_tool -id "$new_id" "$macho"
                        fi
                    fi
                    ;;
            esac

            while IFS= read -r dep; do
                dep="${dep%% (compatibility version*}"
                [ -n "$dep" ] || continue

                dep_name="$(basename "$dep")"
                # Loader-relative references are portable only when the
                # referenced file is actually present beside the Mach-O that
                # loads it. ICU commonly ships this way.
                if [[ "$dep" == @loader_path/* ]]; then
                    dep_path="$staged_dir/${macho_rel%/*}/${dep#@loader_path/}"
                    if [ ! -e "$dep_path" ]; then
                        dependency_source=""
                        for search_root in "$POSTGRES_DIR/lib" /opt/homebrew/opt /usr/local/opt /opt/homebrew/Cellar /usr/local/Cellar; do
                            if [ -d "$search_root" ]; then
                                dependency_source="$(find -L "$search_root" \( -type f -o -type l \) -name "$dep_name" -print 2>/dev/null | sed -n '1p')"
                                [ -n "$dependency_source" ] && break
                            fi
                        done
                        if [ -n "$dependency_source" ]; then
                            mkdir -p "$(dirname "$dep_path")"
                            cp -Lf "$dependency_source" "$dep_path"
                            copied_external=1
                        fi
                    fi
                    continue
                fi

                # System libraries and executable-relative references are
                # supplied by macOS or are already portable.
                case "$dep" in
                    /System/*|/usr/lib/*|@executable_path/*)
                        continue
                        ;;
                esac

                # Avoid BSD find -quit here; on some Xcode runner images it
                # emits a spurious "stdout: Undefined error: 0" while the
                # bundle is being modified.
                target="$(find "$staged_dir/lib" \( -type f -o -type l \) -name "$dep_name" -print | sed -n '1p')"
                if [ -z "$target" ] && [ -f "$dep" ]; then
                    target="$staged_dir/lib/$dep_name"
                    cp -Lf "$dep" "$target"
                    copied_external=1
                fi
                # Homebrew libraries commonly use @rpath for sibling
                # dependencies (for example ICU's libicudata). Resolve those
                # from Homebrew's opt directories when they are not already
                # present in the staged PostgreSQL tree.
                if [ -z "$target" ] && [[ "$dep" == @rpath/* ]]; then
                    dependency_source=""
                    for search_root in "$POSTGRES_DIR/lib" /opt/homebrew/opt /usr/local/opt /opt/homebrew/Cellar /usr/local/Cellar; do
                        if [ -d "$search_root" ]; then
                            dependency_source="$(find -L "$search_root" \( -type f -o -type l \) -name "$dep_name" -print 2>/dev/null | sed -n '1p')"
                            [ -n "$dependency_source" ] && break
                        fi
                    done
                    if [ -n "$dependency_source" ]; then
                        target="$staged_dir/lib/$dep_name"
                        cp -Lf "$dependency_source" "$target"
                        copied_external=1
                    fi
                fi
                [ -n "$target" ] || continue

                target_rel="${target#"$staged_dir/"}"
                current_dir="${macho_rel%/*}"
                case "$current_dir" in
                    bin)
                        new_dep="@loader_path/../$target_rel"
                        ;;
                    lib)
                        new_dep="@loader_path/${target_rel#lib/}"
                        ;;
                    lib/postgresql)
                        if [[ "$target_rel" == lib/postgresql/* ]]; then
                            new_dep="@loader_path/${target_rel#lib/postgresql/}"
                        else
                            new_dep="@loader_path/../../$target_rel"
                        fi
                        ;;
                    *)
                        echo "ERROR: Unsupported PostgreSQL Mach-O location: $macho_rel"
                        exit 1
                        ;;
                esac

                if [ "$dep" != "$new_dep" ]; then
                    install_name_tool -change "$dep" "$new_dep" "$macho"
                fi
            done < <(otool -L "$macho" | tail -n +2 | sed -E 's/^[[:space:]]+([^[:space:]]+).*/\1/')
        done < <(find "$staged_dir" -type f -print0)

        [ "$copied_external" -eq 0 ] && break
    done

    # Fail the build if any bundled Mach-O still points outside the app. This
    # catches Homebrew, MacPorts, custom /Library, and unresolved @rpath
    # references before a DMG is published.
    while IFS= read -r -d '' macho; do
        if ! file -b "$macho" | grep -q 'Mach-O'; then
            continue
        fi
        macho_rel="${macho#"$staged_dir/"}"
        case "$macho_rel" in
            lib/postgresql/pgxs/*)
                continue
                ;;
        esac
        while IFS= read -r dep; do
            dep="${dep%% (compatibility version*}"
            case "$dep" in
                ""|/System/*|/usr/lib/*|@loader_path/*|@executable_path/*)
                    if [[ "$dep" == @loader_path/* ]]; then
                        dep_path="$staged_dir/${macho_rel%/*}/${dep#@loader_path/}"
                        if [ ! -e "$dep_path" ]; then
                            echo "ERROR: PostgreSQL bundle references a missing loader-path dependency: $macho -> $dep"
                            exit 1
                        fi
                    fi
                    continue
                    ;;
                *)
                    echo "ERROR: PostgreSQL bundle contains a non-portable dependency: $macho -> $dep"
                    exit 1
                    ;;
            esac
        done < <(otool -L "$macho" 2>/dev/null | tail -n +2 | sed -E 's/^[[:space:]]+([^[:space:]]+).*/\1/')
    done < <(find "$staged_dir" -type f -print0)

    # Exercise the exact binary that failed in the downloaded application.
    # This verifies that dyld can resolve libpq and its transitive libraries
    # before jpackage creates the DMG.
    "$staged_dir/bin/initdb" --version >/dev/null
    "$staged_dir/bin/pg_ctl" --version >/dev/null
    "$staged_dir/bin/postgres" --version >/dev/null

    POSTGRES_DIR="$staged_dir"
}

# 1. Clean and build the fat jar
echo "Packaging Maven project..."
mvn clean package -DskipTests

# 2. Clean previous build artifacts
echo "Cleaning output directory..."
rm -rf "$OUTPUT_DIR"
mkdir -p "$OUTPUT_DIR/app-image"

# Stage PostgreSQL only after cleaning the output directory; the staging
# directory lives inside OUTPUT_DIR and must survive until jpackage runs.
prepare_macos_postgres_bundle

# 3. Create Custom JRE via jlink
echo "Generating custom JRE with jlink..."
"$JAVA_HOME/bin/jlink" \
  --no-header-files \
  --no-man-pages \
  --compress=zip-6 \
  --add-modules "$MODULES" \
  --output "$OUTPUT_DIR/custom-jre"

# 4. Generate native app image and dmg with jpackage
echo "Running jpackage..."
"$JAVA_HOME/bin/jpackage" \
  --type dmg \
  --dest "$OUTPUT_DIR" \
  --name "$APP_NAME" \
  --input target \
  --main-jar "$FAT_JAR" \
  --main-class "$MAIN_CLASS" \
  --runtime-image "$OUTPUT_DIR/custom-jre" \
  --app-content "$POSTGRES_DIR" \
  --app-version "$APP_VERSION" \
  --java-options "-XX:+UseZGC" \
  --java-options "-XX:+ZGenerational" \
  --java-options "-Xmx1G" \
  --java-options "--enable-native-access=ALL-UNNAMED" \
  --icon assets/arogyapos_icon.icns

# 5. Copy support tools into the output directory
echo "Copying support tools (reset-admin, recover-license)..."
cp -f "reset-admin.sh" "$OUTPUT_DIR/reset-admin.sh"
cp -f "recover-license.sh" "$OUTPUT_DIR/recover-license.sh"
chmod +x "$OUTPUT_DIR/reset-admin.sh"
chmod +x "$OUTPUT_DIR/recover-license.sh"

echo ""
echo "[Support Tools Included in Output]"
echo "  reset-admin.sh     - Run on client Mac to reset the admin password."
echo "  recover-license.sh - Run on client Mac to re-activate a license."
echo "  Both scripts use the bundled Java runtime. No Java installation required."
echo ""

echo "=== Build Complete ==="
echo "Application DMG available at: $OUTPUT_DIR"
