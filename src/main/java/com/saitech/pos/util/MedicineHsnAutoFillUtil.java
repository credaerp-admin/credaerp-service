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
            HsnRule.of("antibiotic", HSN_ANTIBIOTIC,
                    List.of("antibiotic", "anti biotic", "antimicrobial"),
                    List.of("cefixime", "ofloxacin", "azithromycin", "amoxicillin", "amoxycillin",
                            "cefpodoxime", "cefuroxime", "ceftriaxone", "levofloxacin", "ciprofloxacin",
                            "meropenem", "linezolid", "gentamicin", "amikacin", "doxycycline",
                            "metronidazole", "tinidazole", "ornidazole")),
            HsnRule.of("analgesic", HSN_ANALGESIC,
                    List.of("analgesic", "pain killer", "anti inflammatory", "nsaid"),
                    List.of("aceclofenac", "diclofenac", "paracetamol", "acetaminophen", "nimesulide",
                            "mefenamic acid", "tramadol", "etoricoxib", "serratiopeptidase")),
            HsnRule.of("antidiabetic", HSN_ANTIDIABETIC,
                    List.of("antidiabetic", "anti diabetic", "diabetes"),
                    List.of("metformin", "glimepiride", "pioglitazone", "voglibose", "teneligliptin")),
            HsnRule.of("antihypertensive", HSN_ANTIHYPERTENSIVE,
                    List.of("antihypertensive", "anti hypertensive", "blood pressure", "cardiac"),
                    List.of("telmisartan", "losartan", "amlodipine", "atenolol", "metoprolol",
                            "cilnidipine", "azilsartan", "olmesartan", "hydrochlorothiazide")),
            HsnRule.of("antiulcer", HSN_ANTIULCER,
                    List.of("antiulcer", "anti ulcer", "ulcer", "gastro", "acid", "ppi"),
                    List.of("omeprazole", "pantoprazole", "rabeprazole", "domperidone",
                            "itopride", "sucralfate", "magaldrate")),
            HsnRule.of("respiratory", HSN_RESPIRATORY,
                    List.of("respiratory", "cough", "cold", "asthma", "bronchodilator"),
                    List.of("montelukast", "levosalbutamol", "salbutamol", "budesonide",
                            "ambroxol", "guaifenesin")),
            HsnRule.of("antihistamine", HSN_ANTIHISTAMINE,
                    List.of("antihistamine", "anti histamine", "allergy"),
                    List.of("levocetirizine", "cetirizine", "loratadine", "fexofenadine",
                            "chlorpheniramine", "pheniramine", "promethazine", "hydroxyzine")),
            HsnRule.of("corticosteroid", HSN_CORTICOSTEROID,
                    List.of("corticosteroid", "steroid", "glucocorticoid"),
                    List.of("deflazacort", "methylprednisolone", "prednisolone",
                            "hydrocortisone", "betamethasone", "beclometasone")),
            HsnRule.of("antiepileptic", HSN_ANTIEPILEPTIC,
                    List.of("antiepileptic", "anti epileptic", "seizure", "neurology"),
                    List.of("clonazepam", "valproate", "levetiracetam", "carbamazepine", "zolpidem")),
            HsnRule.of("vitamin", HSN_VITAMIN,
                    List.of("vitamin", "supplement", "nutrition", "calcium"),
                    List.of("methylcobalamin", "vitamin b12", "folic acid", "calcium")),
            HsnRule.of("antifungal", HSN_ANTIFUNGAL,
                    List.of("antifungal", "anti fungal", "fungal"),
                    List.of("fluconazole", "itraconazole", "terbinafine", "ketoconazole")),
            HsnRule.of("antiviral", HSN_ANTIVIRAL,
                    List.of("antiviral", "anti viral", "viral"),
                    List.of("acyclovir", "zidovudine")),
            HsnRule.of("immunosuppressant", HSN_IMMUNOSUPPRESSANT,
                    List.of("immunosuppressant", "immuno suppressant", "transplant", "immune"),
                    List.of("azathioprine", "methotrexate"))
    );

    private MedicineHsnAutoFillUtil() {
    }

    public static HsnSuggestion suggest(String currentHsn, String categoryName, String genericName, String itemName) {
        String normalizedCurrent = HsnMasterDAO.normalizeHsnCode(currentHsn);
        if (normalizedCurrent.length() == 8) {
            return new HsnSuggestion(normalizedCurrent, "manual", "existing 8-digit HSN", null, false);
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
        return HsnMasterDAO.normalizeHsnCode(currentHsn).length() < 8;
    }

    private static HsnRule findCategoryRule(String normalizedCategory) {
        if (normalizedCategory.isBlank()) {
            return null;
        }
        for (HsnRule rule : RULES) {
            for (String keyword : rule.categoryKeywords) {
                if (normalizedCategory.contains(keyword)) {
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
        for (HsnRule rule : RULES) {
            int score = countKeywordMatches(searchableText, rule.ingredientKeywords);
            if (score > bestScore) {
                bestScore = score;
                bestRule = rule;
            }
        }
        return bestScore > 0 ? bestRule : null;
    }

    private static int countKeywordMatches(String searchableText, List<String> keywords) {
        int count = 0;
        for (String keyword : keywords) {
            if (searchableText.contains(keyword)) {
                count++;
            }
        }
        return count;
    }

    private static String firstMatchingKeyword(String searchableText, List<String> keywords) {
        for (String keyword : keywords) {
            if (searchableText.contains(keyword)) {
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
