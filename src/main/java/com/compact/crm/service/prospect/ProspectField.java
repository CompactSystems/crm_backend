package com.compact.crm.service.prospect;

import com.compact.crm.entity.Prospect;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

// The importable prospect fields, with the column headings that are recognised
// automatically (Apollo, Prospeo and common generic names). The aliases only
// PROPOSE a mapping - the administrator can change every one, so a file from an
// unknown provider works through the same screen. Aliases are in priority order;
// they are compared ignoring case, spaces and punctuation.
public enum ProspectField {

    FIRST_NAME("firstName", "First name", 255, false, Prospect::getFirstName, Prospect::setFirstName, "First Name"),
    LAST_NAME("lastName", "Last name", 255, false, Prospect::getLastName, Prospect::setLastName, "Last Name", "Surname"),
    FULL_NAME("fullName", "Full name", 255, false, Prospect::getFullName, Prospect::setFullName,
            "Full Name", "Name", "Contact Name", "Contact Person", "Person Name"),
    JOB_TITLE("jobTitle", "Job title", 255, false, Prospect::getJobTitle, Prospect::setJobTitle,
            "Job Title", "Title", "Designation", "Position"),
    SENIORITY("seniority", "Seniority", 255, false, Prospect::getSeniority, Prospect::setSeniority, "Seniority", "Job seniority"),
    DEPARTMENT("department", "Department", 500, false, Prospect::getDepartment, Prospect::setDepartment,
            "Departments", "Department", "Job department"),
    EMAIL("email", "Email", 255, false, Prospect::getEmail, Prospect::setEmail,
            "Email", "Email Address", "Work Email", "Primary Email", "Email ID"),
    EMAIL_STATUS("emailStatus", "Email status (from the source)", 100, false, Prospect::getEmailStatus, Prospect::setEmailStatus,
            "Email Status", "Email Verification Status"),
    SECONDARY_EMAIL("secondaryEmail", "Secondary email", 255, false, Prospect::getSecondaryEmail, Prospect::setSecondaryEmail,
            "Secondary Email", "Alternate Email", "Personal Email"),
    WORK_PHONE("workPhone", "Direct work phone", 100, false, Prospect::getWorkPhone, Prospect::setWorkPhone,
            "Work Direct Phone", "Direct Phone", "Direct Dial", "Work Phone"),
    MOBILE_PHONE("mobilePhone", "Mobile phone", 100, false, Prospect::getMobilePhone, Prospect::setMobilePhone,
            "Mobile Phone", "Mobile", "Mobile Number"),
    LINKEDIN_URL("linkedinUrl", "Person LinkedIn URL", 500, false, Prospect::getLinkedinUrl, Prospect::setLinkedinUrl,
            "Person Linkedin Url", "LinkedIn URL", "LinkedIn", "LinkedIn Profile"),
    CITY("city", "Person city", 255, false, Prospect::getCity, Prospect::setCity, "City", "Person city"),
    STATE("state", "Person state", 255, false, Prospect::getState, Prospect::setState, "State", "Person state"),
    COUNTRY("country", "Person country", 255, false, Prospect::getCountry, Prospect::setCountry, "Country", "Person country"),
    POSTAL_CODE("postalCode", "Person postal code", 50, false, Prospect::getPostalCode, Prospect::setPostalCode,
            "Postal Code", "Pincode", "Pin Code", "Zip", "Zip Code"),

    COMPANY_NAME("companyName", "Company name", 255, true, Prospect::getCompanyName, Prospect::setCompanyName,
            "Company Name", "Company", "Organization", "Organisation", "Account Name"),
    COMPANY_WEBSITE("companyWebsite", "Company website / domain", 500, true, Prospect::getCompanyWebsite, Prospect::setCompanyWebsite,
            "Website", "Company website", "Company Domain", "Domain"),
    COMPANY_LINKEDIN_URL("companyLinkedinUrl", "Company LinkedIn URL", 500, true, Prospect::getCompanyLinkedinUrl, Prospect::setCompanyLinkedinUrl,
            "Company Linkedin Url"),
    COMPANY_PHONE("companyPhone", "Company phone", 100, true, Prospect::getCompanyPhone, Prospect::setCompanyPhone,
            "Company Phone", "Company HQ Phone", "Corporate Phone"),
    COMPANY_ADDRESS("companyAddress", "Company address", 500, true, Prospect::getCompanyAddress, Prospect::setCompanyAddress,
            "Company Address", "Company raw address"),
    COMPANY_CITY("companyCity", "Company city", 255, true, Prospect::getCompanyCity, Prospect::setCompanyCity, "Company City"),
    COMPANY_STATE("companyState", "Company state", 255, true, Prospect::getCompanyState, Prospect::setCompanyState, "Company State"),
    COMPANY_COUNTRY("companyCountry", "Company country", 255, true, Prospect::getCompanyCountry, Prospect::setCompanyCountry, "Company Country"),
    INDUSTRY("industry", "Industry / sector", 255, true, Prospect::getIndustry, Prospect::setIndustry,
            "Industry", "Sector", "Company industry"),
    COMPANY_DESCRIPTION("companyDescription", "Company description", 5000, true, Prospect::getCompanyDescription, Prospect::setCompanyDescription,
            "Company description", "What the Company Does", "Short Description"),
    FIT_NOTES("fitNotes", "Enrichment notes (why UPS fits)", 5000, true, Prospect::getFitNotes, Prospect::setFitNotes,
            "Why UPS Fits", "Why It Fits", "Enrichment Notes"),
    TARGET_TITLES("targetTitles", "Target titles", 2000, true, Prospect::getTargetTitles, Prospect::setTargetTitles,
            "Apollo Target Titles", "Target Titles", "ICP Target Titles"),

    SOURCE_OWNER("sourceOwner", "Source account owner", 255, false, Prospect::getSourceOwner, Prospect::setSourceOwner,
            "Account Owner", "Contact Owner", "Owner");

    private final String key;
    private final String label;
    private final int maxLength;
    private final boolean companyLevel;
    private final Function<Prospect, String> getter;
    private final BiConsumer<Prospect, String> setter;
    private final List<String> aliases;

    ProspectField(String key, String label, int maxLength, boolean companyLevel,
                  Function<Prospect, String> getter, BiConsumer<Prospect, String> setter, String... aliases) {
        this.key = key;
        this.label = label;
        this.maxLength = maxLength;
        this.companyLevel = companyLevel;
        this.getter = getter;
        this.setter = setter;
        this.aliases = Arrays.asList(aliases);
    }

    public String key() {
        return key;
    }

    public String label() {
        return label;
    }

    public int maxLength() {
        return maxLength;
    }

    // May also come from a separate company sheet.
    public boolean companyLevel() {
        return companyLevel;
    }

    public String read(Prospect prospect) {
        return getter.apply(prospect);
    }

    public void apply(Prospect prospect, String value) {
        setter.accept(prospect, value);
    }

    public static ProspectField byKey(String key) {
        for (ProspectField f : values()) {
            if (f.key.equals(key)) {
                return f;
            }
        }
        throw new IllegalArgumentException("Unknown field in the column mapping: " + key);
    }

    private static String normalizeHeader(String header) {
        return header == null ? "" : header.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "");
    }

    // field key -> column index. Each column is proposed for at most one field.
    public static Map<String, Integer> suggest(List<String> headers, boolean companySheet) {

        List<String> normalized = new ArrayList<>(headers.stream().map(ProspectField::normalizeHeader).toList());
        Map<String, Integer> mapping = new LinkedHashMap<>();

        for (ProspectField field : values()) {

            if (companySheet && !field.companyLevel) {
                continue;
            }

            for (String alias : field.aliases) {
                int index = normalized.indexOf(normalizeHeader(alias));
                if (index >= 0) {
                    mapping.put(field.key, index);
                    normalized.set(index, null);    // taken
                    break;
                }
            }
        }

        return mapping;
    }
}
