=========================================
 ArogyaPOS Zero-Loss Offline Updater
=========================================

To patch a client without losing their database, follow these steps:

1. SEND THE PATCH:
When you have fixed a bug or created a new feature, compile the project.
Rename your compiled `ArogyaPOS.jar` to `ArogyaPOS_update.jar`.
Send this new file to the client via Email or WhatsApp.

2. CLIENT INSTRUCTIONS:
Tell the client to:
  a) Download the `ArogyaPOS_update.jar` you sent.
  b) Place it in the exact same desktop folder where `update_arogya.bat` is located.
  c) Double-click `update_arogya.bat`.

HOW IT WORKS SAFELY:
- The script automatically shuts down the running Java app.
- It renames their CURRENT app to `ArogyaPOS_backup.jar` (so you can rollback if your new code crashes).
- It applies the new code by replacing the primary JAR.
- It restarts the app automatically.
- Their PostgreSQL database is NEVER touched by this script, guaranteeing absolutely 0 data loss. Upon restarting, your new code (Hibernate/JDBC) will natively upgrade the client's local database schema if needed.
