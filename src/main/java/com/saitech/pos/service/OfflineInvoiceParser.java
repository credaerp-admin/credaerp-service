package com.saitech.pos.service;

import com.saitech.pos.model.InvoiceExtractedData;
import java.io.File;

public interface OfflineInvoiceParser {
    InvoiceExtractedData parse(File file) throws Exception;
}
