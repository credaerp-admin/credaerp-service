package com.saitech.pos.util;

import java.util.List;

/**
 * Column layouts for inventory master setup screens.
 * Each master shows only fields that match its form and data model.
 */
public final class MasterColumnPresets {

    private MasterColumnPresets() {}

    public static List<MasterColumnDef> forEntity(String entityName) {
        if (entityName == null) {
            return nameAndDescription();
        }
        return switch (entityName) {
            case "Brand" -> brand();
            case "Unit" -> unit();
            case "Category" -> category("Category Name");
            case "Sub Category" -> category("Sub-Category Name");
            case "Manufacturer" -> manufacturer();
            case "Doctor" -> doctor();
            case "Rack" -> rack();
            case "Item Group" -> itemGroup();
            case "Schedule" -> schedule();
            case "Tax" -> tax();
            case "Content (Drug Salt)" -> content();
            default -> nameAndDescription();
        };
    }

    public static List<MasterColumnDef> brand() {
        return List.of(
                MasterColumnDef.editable("Brand Name", "getName", "setName", 200),
                MasterColumnDef.editable("Description", "getDescription", "setDescription", 280));
    }

    public static List<MasterColumnDef> unit() {
        return List.of(
                MasterColumnDef.editable("Unit Code", "getUnitCode", "setUnitCode", 100),
                MasterColumnDef.editable("Unit Name", "getName", "setName", 160),
                MasterColumnDef.editable("Symbol", "getSymbol", "setSymbol", 90),
                MasterColumnDef.editable("Description", "getDescription", "setDescription", 220));
    }

    private static List<MasterColumnDef> category(String nameHeader) {
        return List.of(
                MasterColumnDef.editable(nameHeader, "getName", "setName", 180),
                MasterColumnDef.readOnly("Parent Category", "getParentName", 160),
                MasterColumnDef.editable("Description", "getDescription", "setDescription", 220));
    }

    public static List<MasterColumnDef> manufacturer() {
        return List.of(
                MasterColumnDef.editable("Manufacturer Name", "getName", "setName", 180),
                MasterColumnDef.editable("Contact Person", "getContactPerson", "setContactPerson", 140),
                MasterColumnDef.editable("Phone", "getPhone", "setPhone", 120),
                MasterColumnDef.editable("GST No", "getGstNo", "setGstNo", 140));
    }

    public static List<MasterColumnDef> doctor() {
        return List.of(
                MasterColumnDef.editable("Doctor Name", "getName", "setName", 160),
                MasterColumnDef.editable("Specialization", "getSpecialization", "setSpecialization", 140),
                MasterColumnDef.editable("Registration No", "getRegistrationNo", "setRegistrationNo", 130),
                MasterColumnDef.editable("Phone", "getPhone", "setPhone", 120));
    }

    public static List<MasterColumnDef> rack() {
        return List.of(
                MasterColumnDef.editable("Rack Name", "getName", "setName", 160),
                MasterColumnDef.editable("Location", "getLocation", "setLocation", 160),
                MasterColumnDef.editable("Description", "getDescription", "setDescription", 220));
    }

    public static List<MasterColumnDef> itemGroup() {
        return List.of(
                MasterColumnDef.editable("Group Name", "getName", "setName", 200),
                MasterColumnDef.editable("Description", "getDescription", "setDescription", 280));
    }

    public static List<MasterColumnDef> schedule() {
        return List.of(
                MasterColumnDef.editable("Schedule Name", "getName", "setName", 120),
                MasterColumnDef.editable("Description", "getDescription", "setDescription", 240),
                MasterColumnDef.readOnly("Prescription Required", "isPrescriptionRequired", 140));
    }

    public static List<MasterColumnDef> tax() {
        return List.of(
                MasterColumnDef.editable("Tax Name", "getName", "setName", 160),
                MasterColumnDef.readOnly("Percentage", "getPercentage", 100),
                MasterColumnDef.readOnly("Supply Category", "getTaxType", 140),
                MasterColumnDef.editable("Description", "getDescription", "setDescription", 200));
    }

    public static List<MasterColumnDef> content() {
        return List.of(
                MasterColumnDef.editable("Content Name", "getName", "setName", 200),
                MasterColumnDef.editable("Description", "getDescription", "setDescription", 280));
    }

    private static List<MasterColumnDef> nameAndDescription() {
        return List.of(
                MasterColumnDef.editable("Name", "getName", "setName", 200),
                MasterColumnDef.editable("Description", "getDescription", "setDescription", 280));
    }
}
