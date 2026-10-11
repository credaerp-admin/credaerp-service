package com.saitech.pos.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GstPortalJsonValidatorTest {

    @Test
    void acceptsPortalStyleGstr1Json() {
        String json = """
                {
                  "version": "1.1",
                  "gstin": "27AHQPA7588L1ZJ",
                  "fp": "082026",
                  "gt": 100000.00,
                  "cur_gt": 25000.00,
                  "b2b": [{
                    "ctin": "27AABCE2207R1Z5",
                    "inv": [{
                      "inum": "INV001",
                      "idt": "15-08-2026",
                      "val": 1180.00,
                      "pos": "27",
                      "rchrg": "N",
                      "inv_typ": "R",
                      "itms": [{
                        "num": 1,
                        "itm_det": {
                          "rt": 18.00,
                          "txval": 1000.00,
                          "camt": 90.00,
                          "samt": 90.00,
                          "iamt": 0.00,
                          "csamt": 0.00
                        }
                      }]
                    }]
                  }],
                  "b2cs": [],
                  "b2cl": [],
                  "cdnr": [],
                  "cdnur": [],
                  "hsn": {"data": []},
                  "nil": {"inv": []}
                }
                """;

        assertDoesNotThrow(() -> GstPortalJsonValidator.requireUploadReady("GSTR1", json));
    }

    @Test
    void rejectsInternalWorkpaperJsonAsPortalUpload() {
        String json = """
                {
                  "gstin": "27AHQPA7588L1ZJ",
                  "return_type": "CMP08",
                  "basis": "Books-derived CA review summary",
                  "rows": []
                }
                """;

        List<String> issues = GstPortalJsonValidator.validate("CMP08", json);
        assertFalse(issues.isEmpty());
        assertTrue(issues.get(0).contains("workpaper"));
        assertThrows(IllegalArgumentException.class,
                () -> GstPortalJsonValidator.requireUploadReady("CMP08", json));
    }

    @Test
    void rejectsMalformedGstr1Json() {
        String json = """
                {
                  "gstin": "BAD",
                  "fp": "202608",
                  "gt": 100,
                  "cur_gt": 50,
                  "b2b": []
                }
                """;

        List<String> issues = GstPortalJsonValidator.validate("GSTR1", json);
        assertTrue(issues.stream().anyMatch(i -> i.contains("gstin")));
        assertTrue(issues.stream().anyMatch(i -> i.contains("fp")));
    }

    @Test
    void rejectsGstr3bAsDirectUploadJson() {
        String json = """
                {
                  "gstin": "27AHQPA7588L1ZJ",
                  "ret_period": "082026",
                  "sup_details": {},
                  "itc_elg": {}
                }
                """;

        List<String> issues = GstPortalJsonValidator.validate("GSTR3B", json);
        assertTrue(issues.stream().anyMatch(i -> i.contains("Returns Dashboard")));
        assertThrows(IllegalArgumentException.class,
                () -> GstPortalJsonValidator.requireUploadReady("GSTR3B", json));
    }
}
