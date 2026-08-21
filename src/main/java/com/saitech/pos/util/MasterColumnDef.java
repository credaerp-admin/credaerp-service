package com.saitech.pos.util;

/**
 * Defines one column in an inventory master setup table.
 */
public record MasterColumnDef(
        String header,
        String getterName,
        String setterName,
        double prefWidth) {

    public static MasterColumnDef readOnly(String header, String getterName, double prefWidth) {
        return new MasterColumnDef(header, getterName, null, prefWidth);
    }

    public static MasterColumnDef editable(String header, String getterName, String setterName, double prefWidth) {
        return new MasterColumnDef(header, getterName, setterName, prefWidth);
    }

    public boolean editable() {
        return setterName != null && !setterName.isBlank();
    }
}
