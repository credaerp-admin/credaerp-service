# Client PostgreSQL requirement

PostgreSQL is not bundled in the CredaERP Windows installer. Install PostgreSQL 17
separately on each client machine, start its service, and make sure it accepts
connections on `localhost:5432`.

CredaERP uses the configured PostgreSQL credentials from `src/main/resources/config.properties`
and creates `pos_db` on first launch when the configured user has permission.
