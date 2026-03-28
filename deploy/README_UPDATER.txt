=============================================
 AROGYAPOS ZERO-LOSS INSTALL / UPDATE GUIDE
=============================================

PURPOSE
-------
This guide explains the compact installation and software update flow without touching the client's live database.


1. WHAT THIS FLOW IS FOR
------------------------

Use the installer when:

- a new client machine is being prepared
- the app should be placed in the standard client folder
- desktop launchers should be created automatically

Use the updater when:

- a bug fix is ready
- a feature release is ready
- the client needs a patched application JAR

The install/update flow is designed to replace application code safely.

It does NOT:

- delete the database
- reset user data
- clear transaction history


2. STANDARD FILE LOCATIONS
--------------------------

Installed application folder:

- Windows: `%USERPROFILE%\ArogyaPOS`
- macOS: `~/ArogyaPOS`

Desktop launchers created by the installer:

- `ArogyaPOS`
- `Update ArogyaPOS`


3. NEW CLIENT INSTALLATION
--------------------------

Windows:

1. Extract the release zip
2. Double-click `install_client.bat`
3. Start the app from the created desktop shortcut

macOS:

1. Extract the release zip
2. Double-click `install_client.command`
3. Start the app from the created desktop launcher

What the installer does:

- copies the application files into the client's ArogyaPOS folder
- preserves existing `config.properties` if already present
- creates a config file from template if missing
- creates desktop launchers
- does not touch the PostgreSQL database


4. BEFORE SENDING AN UPDATE
---------------------------

Always do these checks first:

1. Confirm the client has a recent successful backup
2. Confirm the patch JAR is the correct build
3. Rename the delivered file exactly as required by your update process
4. Confirm the client knows where the installed ArogyaPOS folder is located

Recommended pre-update instruction to client:

- close ArogyaPOS fully
- verify backup health in Database Settings if possible
- keep only one update JAR in the ArogyaPOS folder


5. STANDARD CLIENT UPDATE FLOW
------------------------------

1. Send the new JAR to the client
2. Client downloads the file
3. Client places the new file in the installed ArogyaPOS folder and names it:

   ArogyaPOS_update.jar

4. Client double-clicks:

   Update ArogyaPOS

   or:

   update_arogya.bat / update_arogya.sh


6. WHAT THE UPDATER DOES SAFELY
-------------------------------

The updater is expected to:

- stop the running ArogyaPOS application
- keep a rollback copy of the old JAR
- replace the old application JAR with the new one
- restart the application through the normal launcher

Database safety rule:

- the PostgreSQL database is not replaced by the updater
- only application code is replaced
- schema changes, if any, are handled by the application startup logic


7. WHY THIS IS IMPORTANT
------------------------

Without a safe updater, patching a client usually risks:

- overwriting the wrong files
- forcing a reinstall
- losing the currently working application JAR
- operator downtime during business hours

With the install/update flow, the code changes but the client data remains in place.


8. ROLLBACK PLAN
----------------

If the new build causes issues:

1. stop the app
2. restore the backup JAR created by the updater
3. restart the older version
4. keep the latest database backup safe before retrying another patch


9. WHAT THE CLIENT SHOULD BE TOLD
---------------------------------

Tell the client clearly:

- the update changes the software, not their live data
- they should not rename the update JAR to anything except `ArogyaPOS_update.jar`
- they should not move the database manually
- they should not run the update during active billing unless instructed


10. BEST PRACTICE FOR PRODUCTION PATCHES
----------------------------------------

For every production patch:

- take or confirm a fresh backup
- patch outside the busiest billing window
- run a quick smoke test after restart
- verify printer, POS open, inventory open, purchase open, and reports open


11. SUMMARY
-----------

The installer and updater exist so you can deploy or patch the application without risking the pharmacy's live business data.

Two simple rules:

- install once with the one-click installer
- patch later with the one-click updater
- never touch the live database manually unless you are doing a deliberate backup or restore operation
