=========================================
 ArogyaPOS ZERO-LOSS OFFLINE UPDATER
=========================================

PURPOSE
-------
This guide explains how to send a software update to a client without touching their live database.


1. WHAT THIS UPDATER IS FOR
---------------------------

Use the updater when:

- a bug fix is ready
- a feature release is ready
- the client needs a patched application JAR

The updater is designed to replace application code safely.

It does NOT:

- delete the database
- reset user data
- clear transaction history


2. BEFORE SENDING AN UPDATE
---------------------------

Always do these checks first:

1. Confirm the client has a recent successful backup
2. Confirm the patch JAR is the correct build
3. Rename the delivered file exactly as required by your update process
4. Confirm the client knows where the update script is located

Recommended pre-update instruction to client:

- close ArogyaPOS fully
- verify backup health in Database Settings if possible
- keep only one update JAR in the update folder


3. STANDARD CLIENT UPDATE FLOW
------------------------------

1. Send the new JAR to the client
2. Client downloads the file
3. Client places the new file in the same folder as the updater script
4. Client double-clicks:

   update_arogya.bat

   or the equivalent shell script on non-Windows setups


4. WHAT THE UPDATER DOES SAFELY
-------------------------------

The updater is expected to:

- stop the running ArogyaPOS application
- keep a rollback copy of the old JAR
- replace the old application JAR with the new one
- restart the application

Database safety rule:

- the PostgreSQL database is not replaced by the updater
- only application code is replaced
- schema changes, if any, are handled by the application startup logic


5. WHY THIS IS IMPORTANT
------------------------

Without a safe updater, patching a client usually risks:

- overwriting the wrong files
- forcing a reinstall
- losing the currently working application JAR
- operator downtime during business hours

With the updater flow, the code changes but the client data remains in place.


6. ROLLBACK PLAN
----------------

If the new build causes issues:

1. stop the app
2. restore the backup JAR created by the updater
3. restart the older version
4. keep the latest database backup safe before retrying another patch


7. WHAT THE CLIENT SHOULD BE TOLD
---------------------------------

Tell the client clearly:

- the update changes the software, not their live data
- they should not rename the updater script
- they should not move the database manually
- they should not run the update during active billing unless instructed


8. BEST PRACTICE FOR PRODUCTION PATCHES
---------------------------------------

For every production patch:

- take or confirm a fresh backup
- patch outside the busiest billing window
- run a quick smoke test after restart
- verify printer, POS open, inventory open, purchase open, and reports open


9. SUMMARY
----------

The updater exists so you can ship fixes and enhancements without risking the pharmacy's live business data.

One simple rule:

- patch the JAR
- never touch the live database manually unless you are doing a deliberate backup or restore operation
