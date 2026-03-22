# E2E Manual Coverage Matrix

This file maps the client user guide in [PHARMACY_CLIENT_USER_GUIDE.md](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/docs/PHARMACY_CLIENT_USER_GUIDE.md) to the executable regression tests that now cover those workflows.

## Primary Coverage

| User Guide Area | Main Automated Coverage |
| --- | --- |
| Training mode / staff sandbox | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testTrainingModeSandboxFlowFromManual` |
| Normal walk-in billing | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testPosManualFlowsForHoldSplitCreditCollectionsAndCreditNoteRedemption` |
| Hold bill / resume bill | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testPosManualFlowsForHoldSplitCreditCollectionsAndCreditNoteRedemption` |
| Split tender | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testPosManualFlowsForHoldSplitCreditCollectionsAndCreditNoteRedemption` |
| Registered customer sale | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testPosManualFlowsForHoldSplitCreditCollectionsAndCreditNoteRedemption` |
| Credit sale and old-credit settlement | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testPosManualFlowsForHoldSplitCreditCollectionsAndCreditNoteRedemption` |
| Credit note redemption | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testPosManualFlowsForHoldSplitCreditCollectionsAndCreditNoteRedemption` |
| Partial credit note redemption with carry-forward reissue | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testPartialCreditNoteRedemptionReissuesBalance` |
| Invoice history return processing | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testPosManualFlowsForHoldSplitCreditCollectionsAndCreditNoteRedemption` |
| Vendor master / purchase / partial payment | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testProcurementAdjustmentsAndReportsFromManual` |
| Vendor payment | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testProcurementAdjustmentsAndReportsFromManual` |
| Purchase return | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testProcurementAdjustmentsAndReportsFromManual` |
| Debit note / supplier claim | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testProcurementAdjustmentsAndReportsFromManual` |
| Reports generation across operations and compliance | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testProcurementAdjustmentsAndReportsFromManual` |
| Clinical analytics / stock forecasting | [UserManualCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/UserManualCoverageE2ETest.java) `testProcurementAdjustmentsAndReportsFromManual` |

## Supporting Coverage

| User Guide Area | Supporting Automated Coverage |
| --- | --- |
| Main navigation / operational screens | [ScreenCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/ScreenCoverageE2ETest.java) |
| Settings dialogs: user management, pharmacy profile, backup, printer, loyalty, audit logs | [ScreenCoverageE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/ScreenCoverageE2ETest.java) |
| Full business lifecycle baseline: vendor, item, purchase, vendor payment, POS sale, return, reports | [ComprehensiveFlowE2ETest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/ComprehensiveFlowE2ETest.java) |
| FXML/screen load safety for all pages, including onboarding/setup pages that are bypassed in `pos.test.mode` | [FxmlSmokeLoadTest.java](/Users/saikatmac/Documents/ArogyaPOS/ArogyaPOS/src/test/java/com/saitech/pos/e2e/FxmlSmokeLoadTest.java) |

## Notes

- The manual’s SOP, best-practice, and checklist sections are covered indirectly by the operational scenarios above rather than by separate test classes.
- Native OS boundaries such as actual printer hardware dialogs and file-chooser export destinations are still best validated with targeted manual acceptance checks; the application-side print/report flows are covered up to preview/data-generation behavior inside the automated suite.
