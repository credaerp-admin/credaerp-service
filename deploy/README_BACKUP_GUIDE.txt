=============================================================
 AROGYAPOS: ZERO-COST CLOUD DISASTER RECOVERY SETUP
=============================================================

Because ArogyaPOS operates completely offline, the database files and automated backups reside physically on the client's hard drive. 
To protect them from Hardware Failure, Ransomware, Fire, or Theft, you MUST setup automated off-site cloud syncing.

HOW TO SET IT UP ON A NEW CLIENT MACHINE (NO CODE REQUIRED)

Step 1: Download Google Drive Desktop
- Go to: https://www.google.com/drive/download/
- Download and install "Google Drive for Desktop" on the client's pharmacy computer.

Step 2: Sign In
- Create a dedicated free Gmail account for this pharmacy (e.g., "apollopharmacy.pos@gmail.com") or use the owner's existing account.
- Sign into the Google Drive desktop app.

Step 3: Point it to the ArogyaPOS Backups
- In the Google Drive app settings, click "Add a folder" (or "Folders from your computer").
- Browse to the ArogyaPOS installation folder, and select the "backups" folder (e.g., C:\Users\Admin\ArogyaPOS\backups).
- Select "Sync with Google Drive".

THAT'S IT! YOU ARE DONE.

How this protects you infinitely:
1. Every day, the ArogyaPOS Java backend automatically generates a compressed PostgreSQL `.sql` or `.zip` backup and drops it into the `backups/` folder.
2. The moment that file hits the folder, Google Drive detects it and silently beams it up to the Google Cloud in the background.
3. If the client's laptop is stolen at 5:00 PM, they simply buy a new laptop, log into `apollopharmacy.pos@gmail.com`, download the 4:55 PM backup file, use pg_restore, and their entire business is back online without losing a single invoice.
