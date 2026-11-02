package com.saitech.pos;

public class Launcher {
    public static void main(String[] args) {
        if (System.getProperty("os.name", "").toLowerCase().contains("windows")) {
            if (System.getProperty("prism.order") == null) {
                System.setProperty("prism.order", "d3d,sw");
            }
            if (System.getProperty("prism.forceGPU") == null) {
                System.setProperty("prism.forceGPU", "true");
            }
            if (System.getProperty("prism.text") == null) {
                System.setProperty("prism.text", "t2k");
            }
            if (System.getProperty("prism.lcdtext") == null) {
                System.setProperty("prism.lcdtext", "true");
            }
            if (System.getProperty("prism.allowhidpi") == null) {
                System.setProperty("prism.allowhidpi", "true");
            }
        }
        App.main(args);
    }
}