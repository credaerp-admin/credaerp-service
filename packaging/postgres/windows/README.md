# Bundled PostgreSQL for Windows

The release workflow downloads and checksum-verifies the official EDB PostgreSQL 17
Windows binary archive into this directory before running `packaging\\build-win.bat`.

For a local Windows build, place the extracted PostgreSQL binaries at:

```text
packaging\\postgres\\windows\\pgsql\\bin\\pg_ctl.exe
```

The binaries are intentionally not committed to Git. The resulting installer embeds
them under its application directory, and CredaERP initializes the user-writable
database cluster under `%USERPROFILE%\\CredaERP\\data\\pgdata` on first launch.
