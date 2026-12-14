package com.jiawa.lyw.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class ItineraryExpenseModuleBoundaryTests {
    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.jiawa.lyw");

    @Test
    void expenseAccessesOtherModulesOnlyThroughTheirSupportedBoundaries() {
        noClasses().that().resideInAPackage("..itineraryexpense..").should()
                .dependOnClassesThat().resideInAnyPackage("..itinerary.infrastructure..",
                        "..itinerarycollaboration.infrastructure..", "..identity.infrastructure..")
                .check(CLASSES);
    }

    @Test
    void externalModulesCannotAccessExpenseMappersOrHttpAdapters() {
        noClasses().that().resideOutsideOfPackage("..itineraryexpense..").should()
                .dependOnClassesThat().resideInAnyPackage("..itineraryexpense.infrastructure..", "..itineraryexpense.api..")
                .check(CLASSES);
    }
}
