package com.bentzn.flashcards;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Validates the parsed body of knowledge, bok/bok.json (schemaVersion 2), as described in docs/bok-schema.md.
 * Works on the untyped tree produced by Jackson (Map, List, String, Boolean, Integer/Long). A build check: the
 * service does not load the body of knowledge.
 *
 * Author Claude/bentzn
 * Copyright 2026 bentzn
 * SPDX-License-Identifier: Apache-2.0
 */
final class BokValidator {

    static final int SCHEMA_VERSION = 2;
    static final List<String> LST_LEVELS = List.of("essentials", "foundation", "professional", "expert");
    static final int DEPTH_MAX = 4;

    private static final Set<String> SET_KEYS_ROOT = Set.of("schemaVersion", "version", "levels", "profiles", "domains",
            "qualifications", "objectives", "units");
    private static final Set<String> SET_KEYS_PROFILE = Set.of("id", "title", "networks", "status");
    private static final Set<String> SET_KEYS_DOMAIN = Set.of("id", "title", "depth");
    private static final Set<String> SET_KEYS_QUALIFICATION = Set.of("id", "title", "level", "tracks",
            "instructionMinutes", "examMinutes", "proctored", "inventory", "blocks");
    private static final Set<String> SET_KEYS_BLOCK = Set.of("title", "minutes", "objectives");
    private static final Set<String> SET_KEYS_OBJECTIVE = Set.of("id", "qualification", "educational", "assessment",
            "domains", "applicability");
    private static final Set<String> SET_KEYS_UNIT = Set.of("id", "domain", "level", "depth", "title", "statement",
            "objectives", "prerequisites", "referenceOnly", "applicability");
    private static final Set<String> SET_KEYS_APPLICABILITY = Set.of("status", "canton", "daml", "splice", "edition",
            "networks", "deployment", "sourceUrl", "section", "retrievedUtc", "revision", "validatedUtc", "rationale");
    private static final Set<String> SET_STATUS_PROFILE = Set.of("verified", "unverified", "reference_only");
    private static final Set<String> SET_STATUS_APPLICABILITY = Set.of("verified", "pending", "not_applicable");
    private static final Set<String> SET_INVENTORY = Set.of("pending", "complete");
    private static final Set<String> SET_NETWORKS = Set.of("private", "mainnet", "testnet", "devnet");
    private static final Set<String> SET_TRACKS = Set.of("developer", "devops", "rlc");
    private static final List<String> LST_VERIFIED_REQUIRED = List.of("sourceUrl", "section", "retrievedUtc",
            "validatedUtc");

    private static final String PATTERN_DOMAIN = "BOK-[A-Z][0-9]{2}";
    private static final String PATTERN_OBJECTIVE = "OBJ-[A-Z][0-9]{2}(\\.[0-9]{2})?";
    private static final String PATTERN_UNIT = "KU-[A-Z][0-9]{2}\\.[0-9]{3}";
    private static final String PATTERN_ID = "[A-Z][A-Z0-9-]*";
    private static final String PATTERN_UTC = "[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}(:[0-9]{2})?Z";


    private BokValidator() {
    }


    /**
     * @param root parsed JSON document
     * @return list of errors, empty if the body of knowledge is valid
     */
    static List<String> validate(Object root) {
        List<String> lstErrors = new ArrayList<>();
        if (!(root instanceof Map<?, ?> mapRoot)) {
            lstErrors.add("$: must be an object");
            return lstErrors;
        }
        checkKeys(mapRoot, SET_KEYS_ROOT, "$", lstErrors);

        Object versionSchema = mapRoot.get("schemaVersion");
        if (!isInteger(versionSchema) || ((Number) versionSchema).longValue() != SCHEMA_VERSION)
            lstErrors.add("schemaVersion: must be " + SCHEMA_VERSION);
        checkText(mapRoot, "version", "$", lstErrors);
        if (!LST_LEVELS.equals(mapRoot.get("levels")))
            lstErrors.add("levels: must be " + LST_LEVELS);

        validateProfiles(mapRoot.get("profiles"), lstErrors);

        // domain id -> depth per level, in the order of LST_LEVELS
        Map<String, int[]> mapDepths = new HashMap<>();
        validateDomains(mapRoot.get("domains"), mapDepths, lstErrors);

        // qualification id -> index of its level; -> proctored; -> inventory complete
        Map<String, Integer> mapLevels = new HashMap<>();
        Map<String, Boolean> mapProctored = new HashMap<>();
        Map<String, Boolean> mapComplete = new HashMap<>();
        // objective id -> the qualification whose block names it
        Map<String, String> mapBlockOf = new HashMap<>();
        validateQualifications(mapRoot.get("qualifications"), mapLevels, mapProctored, mapComplete, mapBlockOf,
                lstErrors);

        // objective id -> its own qualification, in document order; objective id -> its domains
        Map<String, String> mapQualificationOf = new LinkedHashMap<>();
        Map<String, Set<String>> mapDomainsOf = new HashMap<>();
        validateObjectives(mapRoot.get("objectives"), mapDepths, mapLevels, mapProctored, mapBlockOf,
                mapQualificationOf, mapDomainsOf, lstErrors);

        validateUnits(mapRoot.get("units"), mapDepths, mapLevels, mapComplete, mapQualificationOf, mapDomainsOf,
                lstErrors);
        return lstErrors;
    }


    private static void validateProfiles(Object profiles, List<String> lstErrors) {
        if (!(profiles instanceof List<?> lstProfiles)) {
            lstErrors.add("profiles: required array");
            return;
        }
        Set<String> setIds = new HashSet<>();
        for (int i = 0; i < lstProfiles.size(); i++) {
            String path = "profiles[" + i + "]";
            if (!(lstProfiles.get(i) instanceof Map<?, ?> mapProfile)) {
                lstErrors.add(path + ": must be an object");
                continue;
            }
            checkKeys(mapProfile, SET_KEYS_PROFILE, path, lstErrors);
            checkId(mapProfile, PATTERN_ID, setIds, path, lstErrors);
            checkText(mapProfile, "title", path, lstErrors);
            checkEnumList(mapProfile.get("networks"), SET_NETWORKS, false, path + ".networks", lstErrors);
            if (!isOneOf(mapProfile.get("status"), SET_STATUS_PROFILE))
                lstErrors.add(path + ".status: must be one of " + sorted(SET_STATUS_PROFILE));
        }
    }


    private static void validateDomains(Object domains, Map<String, int[]> mapDepths, List<String> lstErrors) {
        if (!(domains instanceof List<?> lstDomains) || lstDomains.isEmpty()) {
            lstErrors.add("domains: required non-empty array");
            return;
        }
        Set<String> setIds = new HashSet<>();
        for (int i = 0; i < lstDomains.size(); i++) {
            String path = "domains[" + i + "]";
            if (!(lstDomains.get(i) instanceof Map<?, ?> mapDomain)) {
                lstErrors.add(path + ": must be an object");
                continue;
            }
            checkKeys(mapDomain, SET_KEYS_DOMAIN, path, lstErrors);
            String id = checkId(mapDomain, PATTERN_DOMAIN, setIds, path, lstErrors);
            checkText(mapDomain, "title", path, lstErrors);

            if (!(mapDomain.get("depth") instanceof Map<?, ?> mapDepth)
                    || !mapDepth.keySet().equals(new HashSet<>(LST_LEVELS))) {
                lstErrors.add(path + ".depth: required object with exactly the levels " + LST_LEVELS);
                continue;
            }
            int[] depths = new int[LST_LEVELS.size()];
            boolean valid = true;
            for (int j = 0; j < LST_LEVELS.size(); j++) {
                Object depth = mapDepth.get(LST_LEVELS.get(j));
                if (!isInteger(depth) || ((Number) depth).longValue() < 0 || ((Number) depth).longValue() > DEPTH_MAX) {
                    lstErrors.add(path + ".depth." + LST_LEVELS.get(j) + ": must be an integer 0.." + DEPTH_MAX);
                    valid = false;
                    continue;
                }
                depths[j] = ((Number) depth).intValue();
                if (j > 0 && valid && depths[j] < depths[j - 1])
                    lstErrors.add(path + ".depth." + LST_LEVELS.get(j) + ": inconsistent depth, lower than at "
                            + LST_LEVELS.get(j - 1));
            }
            if (valid && id != null)
                mapDepths.put(id, depths);
        }
    }


    private static void validateQualifications(Object qualifications, Map<String, Integer> mapLevels,
            Map<String, Boolean> mapProctored, Map<String, Boolean> mapComplete, Map<String, String> mapBlockOf,
            List<String> lstErrors) {
        if (!(qualifications instanceof List<?> lstQualifications) || lstQualifications.isEmpty()) {
            lstErrors.add("qualifications: required non-empty array");
            return;
        }
        Set<String> setIds = new HashSet<>();
        for (int i = 0; i < lstQualifications.size(); i++) {
            String path = "qualifications[" + i + "]";
            if (!(lstQualifications.get(i) instanceof Map<?, ?> mapQualification)) {
                lstErrors.add(path + ": must be an object");
                continue;
            }
            checkKeys(mapQualification, SET_KEYS_QUALIFICATION, path, lstErrors);
            String id = checkId(mapQualification, PATTERN_ID, setIds, path, lstErrors);
            checkText(mapQualification, "title", path, lstErrors);
            checkEnumList(mapQualification.get("tracks"), SET_TRACKS, true, path + ".tracks", lstErrors);

            int idxLevel = levelIndex(mapQualification.get("level"));
            if (idxLevel < 0)
                lstErrors.add(path + ".level: must be one of " + LST_LEVELS);
            else if (id != null)
                mapLevels.put(id, idxLevel);

            Object proctored = mapQualification.get("proctored");
            if (!(proctored instanceof Boolean flagProctored))
                lstErrors.add(path + ".proctored: required boolean");
            else if (id != null)
                mapProctored.put(id, flagProctored);

            Object inventory = mapQualification.get("inventory");
            if (!isOneOf(inventory, SET_INVENTORY))
                lstErrors.add(path + ".inventory: must be one of " + sorted(SET_INVENTORY));
            else if (id != null)
                mapComplete.put(id, "complete".equals(inventory));

            long minutesExam = minutesOf(mapQualification, "examMinutes", path, lstErrors);
            long minutesInstruction = minutesOf(mapQualification, "instructionMinutes", path, lstErrors);

            if (!(mapQualification.get("blocks") instanceof List<?> lstBlocks) || lstBlocks.isEmpty()) {
                lstErrors.add(path + ".blocks: required non-empty array");
                continue;
            }
            long minutesBlocks = 0;
            boolean validMinutes = minutesExam > 0 && minutesInstruction > 0;
            for (int j = 0; j < lstBlocks.size(); j++) {
                String pathBlock = path + ".blocks[" + j + "]";
                if (!(lstBlocks.get(j) instanceof Map<?, ?> mapBlock)) {
                    lstErrors.add(pathBlock + ": must be an object");
                    validMinutes = false;
                    continue;
                }
                checkKeys(mapBlock, SET_KEYS_BLOCK, pathBlock, lstErrors);
                checkText(mapBlock, "title", pathBlock, lstErrors);
                long minutes = minutesOf(mapBlock, "minutes", pathBlock, lstErrors);
                if (minutes > 0)
                    minutesBlocks += minutes;
                else
                    validMinutes = false;

                if (!(mapBlock.get("objectives") instanceof List<?> lstObjectives) || lstObjectives.isEmpty()) {
                    lstErrors.add(pathBlock + ".objectives: required non-empty array");
                    continue;
                }
                for (Object objective : lstObjectives) {
                    if (!(objective instanceof String idObjective))
                        lstErrors.add(pathBlock + ".objectives: entries must be strings");
                    else if (mapBlockOf.containsKey(idObjective))
                        lstErrors.add(pathBlock + ".objectives: '" + idObjective + "' is already in a block");
                    else
                        mapBlockOf.put(idObjective, id);
                }
            }
            if (validMinutes && minutesBlocks != minutesInstruction)
                lstErrors.add(path + ".instructionMinutes: " + minutesInstruction + " is not the sum of the blocks, "
                        + minutesBlocks);
        }
    }


    private static void validateObjectives(Object objectives, Map<String, int[]> mapDepths,
            Map<String, Integer> mapLevels, Map<String, Boolean> mapProctored, Map<String, String> mapBlockOf,
            Map<String, String> mapQualificationOf, Map<String, Set<String>> mapDomainsOf, List<String> lstErrors) {
        if (!(objectives instanceof List<?> lstObjectives) || lstObjectives.isEmpty()) {
            lstErrors.add("objectives: required non-empty array");
            return;
        }
        Set<String> setIds = new HashSet<>();
        // domain id -> the lowest level index at which an objective names it
        Map<String, Integer> mapLowest = new HashMap<>();
        for (int i = 0; i < lstObjectives.size(); i++) {
            String path = "objectives[" + i + "]";
            if (!(lstObjectives.get(i) instanceof Map<?, ?> mapObjective)) {
                lstErrors.add(path + ": must be an object");
                continue;
            }
            checkKeys(mapObjective, SET_KEYS_OBJECTIVE, path, lstErrors);
            String id = checkId(mapObjective, PATTERN_OBJECTIVE, setIds, path, lstErrors);
            checkText(mapObjective, "educational", path, lstErrors);

            Object qualification = mapObjective.get("qualification");
            Integer idxLevel = mapLevels.get(qualification);
            if (!(qualification instanceof String) || idxLevel == null)
                lstErrors.add(path + ".qualification: unknown qualification '" + qualification + "'");
            else if (id != null)
                mapQualificationOf.put(id, (String) qualification);

            if (mapObjective.containsKey("assessment"))
                checkText(mapObjective, "assessment", path, lstErrors);
            else if (Boolean.TRUE.equals(mapProctored.get(qualification)))
                lstErrors.add(path + ".assessment: required, the qualification is proctored");

            if (id != null) {
                String idBlockOf = mapBlockOf.get(id);
                if (idBlockOf == null)
                    lstErrors.add(path + ": orphan objective, no block names '" + id + "'");
                else if (!idBlockOf.equals(qualification))
                    lstErrors.add(path + ": named by a block of '" + idBlockOf + "', not of its own qualification");
            }

            if (!(mapObjective.get("domains") instanceof List<?> lstDomains) || lstDomains.isEmpty()) {
                lstErrors.add(path + ".domains: required non-empty array");
            }
            else {
                Set<Object> setDomains = new HashSet<>();
                Set<String> setDomainIds = new HashSet<>();
                for (Object domain : lstDomains) {
                    int[] depths = mapDepths.get(domain);
                    if (!setDomains.add(domain))
                        lstErrors.add(path + ".domains: duplicate '" + domain + "'");
                    else if (!(domain instanceof String idDomain) || depths == null)
                        lstErrors.add(path + ".domains: unknown domain '" + domain + "'");
                    else {
                        setDomainIds.add(idDomain);
                        if (idxLevel != null) {
                            if (depths[idxLevel] == 0)
                                lstErrors.add(path + ".domains: inconsistent depth, '" + idDomain
                                        + "' has depth 0 at " + LST_LEVELS.get(idxLevel));
                            mapLowest.merge(idDomain, idxLevel, Math::min);
                        }
                    }
                }
                if (id != null)
                    mapDomainsOf.put(id, setDomainIds);
            }
            validateApplicability(mapObjective.get("applicability"), path + ".applicability", lstErrors);
        }

        for (String idObjective : mapBlockOf.keySet()) {
            if (!setIds.contains(idObjective))
                lstErrors.add("qualifications: a block names the unknown objective '" + idObjective + "'");
        }
        // a domain in scope at a level is covered by an objective of that level or an earlier one
        for (Map.Entry<String, int[]> entry : mapDepths.entrySet()) {
            Integer idxLowest = mapLowest.get(entry.getKey());
            for (int j = 0; j < LST_LEVELS.size(); j++) {
                if (entry.getValue()[j] > 0 && (idxLowest == null || idxLowest > j)) {
                    lstErrors.add("domains: orphan domain, '" + entry.getKey() + "' is in scope at " + LST_LEVELS.get(j)
                            + " and no objective up to that level names it");
                    break;
                }
            }
        }
    }


    private static void validateUnits(Object units, Map<String, int[]> mapDepths, Map<String, Integer> mapLevels,
            Map<String, Boolean> mapComplete, Map<String, String> mapQualificationOf,
            Map<String, Set<String>> mapDomainsOf, List<String> lstErrors) {
        if (!(units instanceof List<?> lstUnits)) {
            lstErrors.add("units: required array");
            return;
        }
        Set<String> setIds = new HashSet<>();
        Set<String> setCovered = new HashSet<>();
        // unit id -> index of its level; unit id -> its prerequisites
        Map<String, Integer> mapUnitLevels = new HashMap<>();
        Map<String, List<String>> mapPrerequisites = new LinkedHashMap<>();
        for (int i = 0; i < lstUnits.size(); i++) {
            String path = "units[" + i + "]";
            if (!(lstUnits.get(i) instanceof Map<?, ?> mapUnit)) {
                lstErrors.add(path + ": must be an object");
                continue;
            }
            checkKeys(mapUnit, SET_KEYS_UNIT, path, lstErrors);
            String id = checkId(mapUnit, PATTERN_UNIT, setIds, path, lstErrors);
            checkText(mapUnit, "title", path, lstErrors);
            checkText(mapUnit, "statement", path, lstErrors);

            Object domain = mapUnit.get("domain");
            int[] depths = mapDepths.get(domain);
            String idDomain = null;
            if (!(domain instanceof String strDomain) || depths == null)
                lstErrors.add(path + ".domain: unknown domain '" + domain + "'");
            else {
                idDomain = strDomain;
                if (id != null && !id.substring(3, 6).equals(strDomain.substring(4)))
                    lstErrors.add(path + ".id: '" + id + "' does not belong to its domain '" + strDomain + "'");
            }

            int idxLevel = levelIndex(mapUnit.get("level"));
            if (idxLevel < 0)
                lstErrors.add(path + ".level: must be one of " + LST_LEVELS);
            else if (id != null)
                mapUnitLevels.put(id, idxLevel);

            Object depth = mapUnit.get("depth");
            if (!isInteger(depth) || ((Number) depth).longValue() < 1 || ((Number) depth).longValue() > DEPTH_MAX)
                lstErrors.add(path + ".depth: must be an integer 1.." + DEPTH_MAX);
            else if (depths != null && idxLevel >= 0 && ((Number) depth).intValue() > depths[idxLevel])
                lstErrors.add(path + ".depth: inconsistent depth, " + depth + " is above the depth of '" + idDomain
                        + "' at " + LST_LEVELS.get(idxLevel) + ", " + depths[idxLevel]);

            Object referenceOnly = mapUnit.get("referenceOnly");
            if (referenceOnly != null && !(referenceOnly instanceof Boolean))
                lstErrors.add(path + ".referenceOnly: must be a boolean");

            if (!(mapUnit.get("objectives") instanceof List<?> lstObjectives)) {
                lstErrors.add(path + ".objectives: required array");
            }
            else {
                if (lstObjectives.isEmpty() && !Boolean.TRUE.equals(referenceOnly))
                    lstErrors.add(path + ".objectives: orphan unit, it names no objective and is not referenceOnly");
                Set<Object> setSeen = new HashSet<>();
                for (Object objective : lstObjectives) {
                    String qualification = mapQualificationOf.get(objective);
                    if (!setSeen.add(objective))
                        lstErrors.add(path + ".objectives: duplicate '" + objective + "'");
                    else if (!(objective instanceof String idObjective) || qualification == null)
                        lstErrors.add(path + ".objectives: unknown objective '" + objective + "'");
                    else {
                        setCovered.add(idObjective);
                        Set<String> setDomains = mapDomainsOf.get(idObjective);
                        if (idDomain != null && setDomains != null && !setDomains.contains(idDomain))
                            lstErrors.add(path + ".objectives: '" + idObjective + "' does not name the unit's domain '"
                                    + idDomain + "'");
                        Integer idxLevelObjective = mapLevels.get(qualification);
                        if (idxLevel >= 0 && idxLevelObjective != null && idxLevelObjective < idxLevel)
                            lstErrors.add(path + ".objectives: '" + idObjective + "' is at "
                                    + LST_LEVELS.get(idxLevelObjective) + ", before the unit's level "
                                    + LST_LEVELS.get(idxLevel));
                    }
                }
            }

            List<String> lstPrerequisites = new ArrayList<>();
            if (mapUnit.containsKey("prerequisites")) {
                if (!(mapUnit.get("prerequisites") instanceof List<?> lstRaw)) {
                    lstErrors.add(path + ".prerequisites: must be an array");
                }
                else {
                    for (Object prerequisite : lstRaw) {
                        if (!(prerequisite instanceof String idPrerequisite))
                            lstErrors.add(path + ".prerequisites: entries must be strings");
                        else if (idPrerequisite.equals(id))
                            lstErrors.add(path + ".prerequisites: '" + id + "' names itself");
                        else if (lstPrerequisites.contains(idPrerequisite))
                            lstErrors.add(path + ".prerequisites: duplicate '" + idPrerequisite + "'");
                        else
                            lstPrerequisites.add(idPrerequisite);
                    }
                }
            }
            if (id != null)
                mapPrerequisites.put(id, lstPrerequisites);

            validateApplicability(mapUnit.get("applicability"), path + ".applicability", lstErrors);
        }

        for (Map.Entry<String, List<String>> entry : mapPrerequisites.entrySet()) {
            Integer idxLevel = mapUnitLevels.get(entry.getKey());
            for (String idPrerequisite : entry.getValue()) {
                Integer idxLevelPrerequisite = mapUnitLevels.get(idPrerequisite);
                if (!mapPrerequisites.containsKey(idPrerequisite))
                    lstErrors.add("units: '" + entry.getKey() + "' names the unknown prerequisite '" + idPrerequisite
                            + "'");
                else if (idxLevel != null && idxLevelPrerequisite != null && idxLevelPrerequisite > idxLevel)
                    lstErrors.add("units: '" + entry.getKey() + "' at " + LST_LEVELS.get(idxLevel)
                            + " has the prerequisite '" + idPrerequisite + "' at " + LST_LEVELS.get(idxLevelPrerequisite));
            }
        }
        checkCycles(mapPrerequisites, lstErrors);

        // a qualification whose inventory is complete has every objective taught by a unit
        for (Map.Entry<String, String> entry : mapQualificationOf.entrySet()) {
            if (Boolean.TRUE.equals(mapComplete.get(entry.getValue())) && !setCovered.contains(entry.getKey()))
                lstErrors.add("units: uncovered objective, '" + entry.getKey() + "' of '" + entry.getValue()
                        + "', whose inventory is complete, is named by no unit");
        }
    }


    /**
     * Reports each unit on a prerequisite cycle once, depth first over the prerequisites that exist.
     */
    private static void checkCycles(Map<String, List<String>> mapPrerequisites, List<String> lstErrors) {
        // 1 being visited, 2 done
        Map<String, Integer> mapState = new HashMap<>();
        for (String id : mapPrerequisites.keySet()) {
            visit(id, mapPrerequisites, mapState, lstErrors);
        }
    }


    private static void visit(String id, Map<String, List<String>> mapPrerequisites, Map<String, Integer> mapState,
            List<String> lstErrors) {
        Integer state = mapState.get(id);
        if (state != null)
            return;
        mapState.put(id, 1);
        for (String idPrerequisite : mapPrerequisites.get(id)) {
            if (!mapPrerequisites.containsKey(idPrerequisite))
                continue;
            if (Integer.valueOf(1).equals(mapState.get(idPrerequisite)))
                lstErrors.add("units: prerequisite cycle, '" + id + "' and '" + idPrerequisite + "'");
            else
                visit(idPrerequisite, mapPrerequisites, mapState, lstErrors);
        }
        mapState.put(id, 2);
    }


    private static void validateApplicability(Object applicability, String path, List<String> lstErrors) {
        if (!(applicability instanceof Map<?, ?> mapApplicability)) {
            lstErrors.add(path + ": required object");
            return;
        }
        checkKeys(mapApplicability, SET_KEYS_APPLICABILITY, path, lstErrors);
        Object status = mapApplicability.get("status");
        if (!isOneOf(status, SET_STATUS_APPLICABILITY)) {
            lstErrors.add(path + ".status: must be one of " + sorted(SET_STATUS_APPLICABILITY));
            return;
        }
        for (Object key : mapApplicability.keySet()) {
            if ("status".equals(key) || "networks".equals(key) || !(key instanceof String strKey))
                continue;
            checkText(mapApplicability, strKey, path, lstErrors);
        }
        if (mapApplicability.containsKey("networks"))
            checkEnumList(mapApplicability.get("networks"), SET_NETWORKS, true, path + ".networks", lstErrors);
        if (mapApplicability.get("sourceUrl") instanceof String url && !url.matches("https://\\S+"))
            lstErrors.add(path + ".sourceUrl: must be an https:// URL without whitespace");
        for (String key : List.of("retrievedUtc", "validatedUtc")) {
            if (mapApplicability.get(key) instanceof String utc && !utc.matches(PATTERN_UTC))
                lstErrors.add(path + "." + key + ": must be UTC, ISO 8601, e.g. 2026-01-31T12:00Z");
        }
        if ("verified".equals(status)) {
            for (String key : LST_VERIFIED_REQUIRED) {
                if (!mapApplicability.containsKey(key))
                    lstErrors.add(path + "." + key + ": required when the status is verified");
            }
        }
        if ("not_applicable".equals(status) && !mapApplicability.containsKey("rationale"))
            lstErrors.add(path + ".rationale: required when the status is not_applicable");
    }


    /**
     * @return the id if it is a string matching the pattern and not seen before, else null
     */
    private static String checkId(Map<?, ?> map, String pattern, Set<String> setIds, String path,
            List<String> lstErrors) {
        Object id = map.get("id");
        if (!(id instanceof String strId) || !strId.matches(pattern)) {
            lstErrors.add(path + ".id: required string matching " + pattern);
            return null;
        }
        if (!setIds.add(strId)) {
            lstErrors.add(path + ".id: duplicate id '" + strId + "'");
            return null;
        }
        return strId;
    }


    private static void checkText(Map<?, ?> map, String key, String path, List<String> lstErrors) {
        if (!(map.get(key) instanceof String text) || text.isEmpty() || !text.equals(text.strip()))
            lstErrors.add(path + "." + key + ": required non-empty string without leading or trailing whitespace");
    }


    private static void checkEnumList(Object value, Set<String> setAllowed, boolean nonEmpty, String path,
            List<String> lstErrors) {
        if (!(value instanceof List<?> lst) || (nonEmpty && lst.isEmpty())) {
            lstErrors.add(path + ": required " + (nonEmpty ? "non-empty " : "") + "array");
            return;
        }
        Set<Object> setSeen = new HashSet<>();
        for (Object entry : lst) {
            if (!isOneOf(entry, setAllowed) || !setSeen.add(entry))
                lstErrors.add(path + ": '" + entry + "' is a duplicate or not one of " + sorted(setAllowed));
        }
    }


    /**
     * @return the positive number of minutes, or 0 after recording an error
     */
    private static long minutesOf(Map<?, ?> map, String key, String path, List<String> lstErrors) {
        Object minutes = map.get(key);
        if (!isInteger(minutes) || ((Number) minutes).longValue() <= 0) {
            lstErrors.add(path + "." + key + ": required integer > 0");
            return 0;
        }
        return ((Number) minutes).longValue();
    }


    private static void checkKeys(Map<?, ?> map, Set<String> setAllowed, String path, List<String> lstErrors) {
        for (Object key : map.keySet()) {
            if (!setAllowed.contains(key))
                lstErrors.add(path + ": unknown field '" + key + "'");
        }
    }


    private static List<String> sorted(Set<String> set) {
        List<String> lst = new ArrayList<>(set);
        lst.sort(null);
        return lst;
    }


    /**
     * Membership without the NullPointerException of Set.of(...).contains(null).
     */
    private static boolean isOneOf(Object value, Collection<String> coll) {
        return value instanceof String && coll.contains(value);
    }


    /**
     * @return the index of the level, or -1 when the value is not one of LST_LEVELS; List.of(...).indexOf(null) throws
     */
    private static int levelIndex(Object value) {
        return value instanceof String ? LST_LEVELS.indexOf(value) : -1;
    }


    private static boolean isInteger(Object value) {
        return value instanceof Integer || value instanceof Long;
    }
}
