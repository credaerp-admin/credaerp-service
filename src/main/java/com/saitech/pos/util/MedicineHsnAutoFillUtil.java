package com.saitech.pos.util;

import com.saitech.pos.dao.HsnMasterDAO;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MedicineHsnAutoFillUtil {
    public static final String HSN_ANTIBIOTIC = "30042099";
    public static final String HSN_ANALGESIC = "30049081";
    public static final String HSN_ANTIDIABETIC = "30049071";
    public static final String HSN_ANTIHYPERTENSIVE = "30049074";
    public static final String HSN_ANTIULCER = "30049082";
    public static final String HSN_ANTIHISTAMINE = "30049083";
    public static final String HSN_CORTICOSTEROID = "30049085";
    public static final String HSN_ANTIEPILEPTIC = "30049086";
    public static final String HSN_VITAMIN = "30049089";
    public static final String HSN_ANTIFUNGAL = "30049090";
    public static final String HSN_ANTIVIRAL = "30049091";
    public static final String HSN_RESPIRATORY = "30049093";
    public static final String HSN_IMMUNOSUPPRESSANT = "30049099";
    public static final String HSN_GENERAL = "30049099";

    private static final List<HsnRule> RULES = List.of(
            // ============ PRIMARY HC CLASSIFICATIONS (30049071-30049099) ============
            HsnRule.of("antibiotic", HSN_ANTIBIOTIC,
                    List.of("antibiotic", "anti biotic", "antimicrobial", "antibacterial", "antiinfective"),
                    List.of("cefixime", "ofloxacin", "azithromycin", "amoxicillin", "amoxycillin",
                            "cefpodoxime", "cefuroxime", "ceftriaxone", "levofloxacin", "ciprofloxacin",
                            "meropenem", "linezolid", "gentamicin", "amikacin", "doxycycline",
                            "metronidazole", "tinidazole", "ornidazole", "roxithromycin", "clarithromycin",
                            "minocycline", "tetracycline", "cloxacillin", "flucloxacillin", "piperacillin",
                            "cephalexin", "ceftazidime", "sulfamethoxazole", "trimethoprim", "penicillin")),

            HsnRule.of("analgesic", HSN_ANALGESIC,
                    List.of("analgesic", "pain killer", "pain relief", "anti inflammatory", "nsaid", "painkiller"),
                    List.of("aceclofenac", "diclofenac", "paracetamol", "acetaminophen", "nimesulide",
                            "mefenamic", "tramadol", "etoricoxib", "serratiopeptidase", "aspirin",
                            "ibuprofen", "ketoprofen", "naproxen", "indomethacin", "meloxicam",
                            "lornoxicam", "piroxicam", "tenoxicam", "diacerein", "celecoxib")),

            HsnRule.of("antidiabetic", HSN_ANTIDIABETIC,
                    List.of("antidiabetic", "anti diabetic", "diabetes", "diabetic", "glucose", "sugar control"),
                    List.of("metformin", "glimepiride", "pioglitazone", "voglibose", "teneligliptin",
                            "sitagliptin", "januvia", "vildagliptin", "saxagliptin", "linagliptin",
                            "gliclazide", "tolbutamide", "glibenclamide", "glyburide", "rosiglitazone",
                            "acarbose", "miglitol", "repaglinide", "nateglinide", "glucagon",
                            "insulin", "dapagliflozin", "empagliflozin", "canagliflozin", "alogliptin")),

            HsnRule.of("antihypertensive", HSN_ANTIHYPERTENSIVE,
                    List.of("antihypertensive", "anti hypertensive", "blood pressure", "hypertension", "cardiac", "bp control"),
                    List.of("telmisartan", "losartan", "amlodipine", "atenolol", "metoprolol",
                            "cilnidipine", "azilsartan", "olmesartan", "hydrochlorothiazide", "nifedipine",
                            "diltiazem", "verapamil", "lisinopril", "enalapril", "ramipril",
                            "captopril", "perindopril", "spironolactone", "furosemide", "chlorthalidone",
                            "indapamide", "atenolol", "propranolol", "labetalol", "carvedilol")),

            HsnRule.of("antiulcer", HSN_ANTIULCER,
                    List.of("antiulcer", "anti ulcer", "ulcer", "gastro", "acid", "ppi", "antacid", "gerd"),
                    List.of("omeprazole", "pantoprazole", "rabeprazole", "lansoprazole", "esomeprazole",
                            "dexlansoprazole", "domperidone", "itopride", "sucralfate", "magaldrate",
                            "ranitidine", "famotidine", "cimetidine", "metoclopramide", "acidity")),

            HsnRule.of("respiratory", HSN_RESPIRATORY,
                    List.of("respiratory", "cough", "cold", "asthma", "bronchodilator", "bronchial", "breathing"),
                    List.of("montelukast", "levosalbutamol", "salbutamol", "budesonide", "ambroxol",
                            "guaifenesin", "terbutaline", "formoterol", "tiotropium", "theophylline",
                            "ipratropium", "beclometasone", "fluticasone", "zafirlukast", "zileuton")),

            HsnRule.of("antihistamine", HSN_ANTIHISTAMINE,
                    List.of("antihistamine", "anti histamine", "allergy", "allergic", "itching"),
                    List.of("levocetirizine", "cetirizine", "loratadine", "fexofenadine",
                            "chlorpheniramine", "pheniramine", "promethazine", "hydroxyzine",
                            "rupatadine", "desloratadine", "bilastine", "astemizole", "terfenadine")),

            HsnRule.of("corticosteroid", HSN_CORTICOSTEROID,
                    List.of("corticosteroid", "steroid", "glucocorticoid", "inflammation"),
                    List.of("deflazacort", "methylprednisolone", "prednisolone", "hydrocortisone",
                            "betamethasone", "beclometasone", "dexamethasone", "triamcinolone",
                            "fluticasone", "mometasone", "clobetasol")),

            HsnRule.of("antiepileptic", HSN_ANTIEPILEPTIC,
                    List.of("antiepileptic", "anti epileptic", "seizure", "neurology", "epilepsy"),
                    List.of("clonazepam", "valproate", "levetiracetam", "carbamazepine", "zolpidem",
                            "phenytoin", "phenobarbitone", "lamotrigine", "oxcarbazepine", "diazepam",
                            "lorazepam", "ethosuximide", "gabapentin", "pregabalin")),

            HsnRule.of("vitamin_mineral", HSN_VITAMIN,
                    List.of("vitamin", "supplement", "nutrition", "calcium", "mineral", "electrolyte", "nutrient"),
                    List.of("methylcobalamin", "vitamin b12", "folic acid", "calcium", "iron",
                            "zinc", "magnesium", "potassium", "sodium", "vitamin d", "vitamin c",
                            "ascorbic acid", "cyanocobalamin", "pyridoxine", "thiamine", "riboflavin",
                            "vitamin b", "vitamin e", "vitamin a", "selenium", "chromium", "copper")),

            HsnRule.of("antifungal", HSN_ANTIFUNGAL,
                    List.of("antifungal", "anti fungal", "fungal", "antifungal"),
                    List.of("fluconazole", "itraconazole", "terbinafine", "ketoconazole",
                            "miconazole", "clotrimazole", "griseofulvin", "amphotericin", "voriconazole",
                            "posaconazole", "caspofungin", "anidulafungin")),

            HsnRule.of("antiviral", HSN_ANTIVIRAL,
                    List.of("antiviral", "anti viral", "viral"),
                    List.of("acyclovir", "zidovudine", "valacyclovir", "famciclovir", "oseltamivir",
                            "zanamivir", "ribavirin", "ganciclovir", "foscarnet", "stavudine", "didanosine")),

            HsnRule.of("immunosuppressant", HSN_IMMUNOSUPPRESSANT,
                    List.of("immunosuppressant", "immuno suppressant", "transplant", "immune"),
                    List.of("azathioprine", "methotrexate", "mycophenolate", "cyclosporine",
                            "tacrolimus", "sirolimus", "everolimus", "basiliximab", "daclizumab")),

            // ============ ADDITIONAL HSN CATEGORIES (30049074) ============
            HsnRule.of("statin", "30049074",
                    List.of("statin", "cholesterol", "lipid", "lipidlowering", "dyslipidemia"),
                    List.of("atorvastatin", "simvastatin", "rosuvastatin", "pravastatin",
                            "lovastatin", "fluvastatin", "pitavastatin", "cerivastatin")),

            HsnRule.of("antiplatelets", "30049074",
                    List.of("antiplatelet", "anticoagulant", "blood thinner", "anticlotting", "anticoagulation"),
                    List.of("aspirin", "warfarin", "clopidogrel", "dabigatran", "apixaban",
                            "rivaroxaban", "edoxaban", "heparin", "enoxaparin", "dalteparin",
                            "tinzaparin", "fondaparinux", "ticagrelor", "prasugrel")),

            HsnRule.of("thyroid", "30049074",
                    List.of("thyroid", "thyroid hormone", "hypothyroid"),
                    List.of("levothyroxine", "liothyronine", "thyroxine", "propylthiouracil", "methimazole",
                            "potassium iodide", "sodium iodide")),

            HsnRule.of("antivertigo", "30049039",
                    List.of("vertigo", "antivertigo", "menieres", "dizziness"),
                    List.of("betahistine", "vertin", "cinnarizine", "dimenhydrinate", "meclizine", "prochlorperazine")),

            HsnRule.of("psychiatric", "30049099",
                    List.of("psychiatric", "antidepressant", "depression", "anxiety", "antipsychotic", "schizophrenia", "mental"),
                    List.of("fluoxetine", "sertraline", "paroxetine", "escitalopram", "citalopram",
                            "venlafaxine", "duloxetine", "mirtazapine", "amitriptyline", "nortriptyline",
                            "aripiprazole", "olanzapine", "risperidone", "quetiapine", "haloperidol",
                            "chlorpromazine", "fluphenazine", "buspirone", "alprazolam", "lorazepam")),

            HsnRule.of("antiinflamm", "30049085",
                    List.of("anti inflammatory", "inflammation", "inflammatory"),
                    List.of("sulphasalazine", "mesalamine", "infliximab", "adalimumab", "etanercept",
                            "leflunomide", "sulfasalazine")),

            HsnRule.of("antihepatitis", "30049091",
                    List.of("hepatitis", "antiviral", "liver"),
                    List.of("interferon", "ribavirin", "lamivudine", "adefovir", "entecavir", "tenofovir")),

            HsnRule.of("antiretroviral", "30049091",
                    List.of("hiv", "antiretroviral", "art"),
                    List.of("efavirenz", "tenofovir", "emtricitabine", "abacavir", "zidovudine",
                            "lopinavir", "ritonavir", "atazanavir", "darunavir")),

            HsnRule.of("dermatological", "30049099",
                    List.of("dermatological", "skin", "eczema", "psoriasis", "acne"),
                    List.of("tretinoin", "adapalene", "benzoyl peroxide", "salicylic", "sulfur",
                            "permethrin", "lindane", "acitretin", "isotretinoin")),

            HsnRule.of("ophthalmic", "30049099",
                    List.of("eye", "ophthalmic", "ocular", "glaucoma"),
                    List.of("timolol", "dorzolamide", "latanoprost", "bimatoprost", "travoprost",
                            "brimonidine", "apraclonidine"))
    );

    private MedicineHsnAutoFillUtil() {
    }

    public static HsnSuggestion suggest(String currentHsn, String categoryName, String genericName, String itemName) {
        String normalizedCurrent = HsnMasterDAO.normalizeHsnCode(currentHsn);
        if (normalizedCurrent.length() >= 6) {
            return new HsnSuggestion(normalizedCurrent, "manual", "existing 6/8-digit HSN", null, false);
        }

        String normalizedCategory = normalize(categoryName);
        String searchableText = normalize(genericName) + " " + normalize(itemName);

        HsnRule categoryMatch = findCategoryRule(normalizedCategory);
        if (categoryMatch != null) {
            return new HsnSuggestion(categoryMatch.hsnCode, categoryMatch.categoryKey,
                    "matched category", categoryMatch.categoryKey, true);
        }

        HsnRule ingredientMatch = findIngredientRule(searchableText);
        if (ingredientMatch != null) {
            String matchedKeyword = firstMatchingKeyword(searchableText, ingredientMatch.ingredientKeywords);
            return new HsnSuggestion(ingredientMatch.hsnCode, ingredientMatch.categoryKey,
                    "matched ingredient keyword", matchedKeyword, true);
        }

        return new HsnSuggestion(HSN_GENERAL, "general", "fallback general medicine classification", null, true);
    }

    public static String suggestHsn(String currentHsn, String categoryName, String genericName, String itemName) {
        return suggest(currentHsn, categoryName, genericName, itemName).hsnCode();
    }

    public static boolean shouldReplaceExisting(String currentHsn) {
        return HsnMasterDAO.normalizeHsnCode(currentHsn).length() < 6;
    }

    private static HsnRule findCategoryRule(String normalizedCategory) {
        if (normalizedCategory.isBlank()) {
            return null;
        }

        // First pass: exact substring matches
        for (HsnRule rule : RULES) {
            for (String keyword : rule.categoryKeywords) {
                if (normalizedCategory.contains(keyword)) {
                    return rule;
                }
            }
        }

        // Second pass: partial/prefix matches (for typing like "diab" → "diabetes")
        for (HsnRule rule : RULES) {
            for (String keyword : rule.categoryKeywords) {
                if (keyword.startsWith(normalizedCategory)) {
                    return rule;
                }
            }
        }

        return null;
    }

    private static HsnRule findIngredientRule(String searchableText) {
        if (searchableText.isBlank()) {
            return null;
        }

        HsnRule bestRule = null;
        int bestScore = 0;
        int bestPrefixScore = 0;  // Track prefix matches separately (higher priority)

        for (HsnRule rule : RULES) {
            int score = countKeywordMatches(searchableText, rule.ingredientKeywords);

            // Count how many keywords START with the search text (prefix matches)
            int prefixScore = 0;
            for (String keyword : rule.ingredientKeywords) {
                if (keyword.startsWith(searchableText) && !searchableText.isBlank()) {
                    prefixScore++;
                }
            }

            // Prefix matches take priority over substring matches
            if (prefixScore > bestPrefixScore) {
                bestPrefixScore = prefixScore;
                bestScore = score;
                bestRule = rule;
            } else if (prefixScore == bestPrefixScore && score > bestScore) {
                bestScore = score;
                bestRule = rule;
            }
        }

        return (bestScore > 0 || bestPrefixScore > 0) ? bestRule : null;
    }

    private static int countKeywordMatches(String searchableText, List<String> keywords) {
        int count = 0;
        for (String keyword : keywords) {
            // Support both: keyword in text, OR text in keyword (for partial typing like "janu" matching "januvia")
            if (searchableText.contains(keyword) || keyword.startsWith(searchableText)) {
                count++;
            }
        }
        return count;
    }

    private static String firstMatchingKeyword(String searchableText, List<String> keywords) {
        // First priority: exact substring match
        for (String keyword : keywords) {
            if (searchableText.contains(keyword)) {
                return keyword;
            }
        }
        // Second priority: keyword starts with the search text (for partial typing like "janu" → "januvia")
        for (String keyword : keywords) {
            if (keyword.startsWith(searchableText) && !searchableText.isBlank()) {
                return keyword;
            }
        }
        return null;
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.toLowerCase(Locale.ROOT)
                .replace('&', ' ')
                .replace('/', ' ')
                .replace('-', ' ')
                .replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    public record HsnSuggestion(String hsnCode, String categoryKey, String source, String matchedKeyword,
                                boolean autoSuggested) {
        public String statusMessage() {
            List<String> parts = new ArrayList<>();
            parts.add("Auto-filled 8-digit HSN " + hsnCode);
            if (categoryKey != null && !categoryKey.isBlank() && !"general".equals(categoryKey)) {
                parts.add("for " + categoryKey);
            }
            if (matchedKeyword != null && !matchedKeyword.isBlank()) {
                parts.add("using keyword '" + matchedKeyword + "'");
            } else if (source != null && !source.isBlank()) {
                parts.add("from " + source);
            }
            parts.add("Verify against supplier bill before saving.");
            return String.join(" ", parts);
        }
    }

    private record HsnRule(String categoryKey, String hsnCode, List<String> categoryKeywords,
                           List<String> ingredientKeywords) {
        private static HsnRule of(String categoryKey, String hsnCode, List<String> categoryKeywords,
                                  List<String> ingredientKeywords) {
            return new HsnRule(categoryKey, hsnCode,
                    normalizeKeywords(categoryKeywords), normalizeKeywords(ingredientKeywords));
        }

        private static List<String> normalizeKeywords(List<String> keywords) {
            List<String> normalized = new ArrayList<>();
            for (String keyword : keywords) {
                normalized.add(normalize(keyword));
            }
            return normalized;
        }
    }
}
