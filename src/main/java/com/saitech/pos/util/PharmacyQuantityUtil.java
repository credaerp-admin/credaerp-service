package com.saitech.pos.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class PharmacyQuantityUtil {

    private PharmacyQuantityUtil() {
    }

    public static BigDecimal computeNetQuantityUnits(int packs, int looseUnits, BigDecimal packSize) {
        BigDecimal effectivePackSize = normalizePackSize(packSize);
        BigDecimal packedUnits = BigDecimal.valueOf(packs).multiply(effectivePackSize);
        return packedUnits.add(BigDecimal.valueOf(looseUnits)).setScale(4, RoundingMode.HALF_UP);
    }

    public static BigDecimal computeEffectivePackCount(int packs, int looseUnits, BigDecimal packSize) {
        BigDecimal effectivePackSize = normalizePackSize(packSize);
        BigDecimal loosePackCount = BigDecimal.valueOf(looseUnits).divide(effectivePackSize, 8, RoundingMode.HALF_UP);
        return BigDecimal.valueOf(packs).add(loosePackCount).setScale(4, RoundingMode.HALF_UP);
    }

    public static BigDecimal calculateTotalValue(BigDecimal packPrice, int packs, int looseUnits, BigDecimal packSize) {
        if (packPrice == null || packPrice.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal effectivePackCount = computeEffectivePackCount(packs, looseUnits, packSize);
        return packPrice.multiply(effectivePackCount).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal normalizePackSize(BigDecimal packSize) {
        if (packSize == null || packSize.compareTo(BigDecimal.ZERO) <= 0) {
            return BigDecimal.ONE;
        }
        return packSize;
    }
}
