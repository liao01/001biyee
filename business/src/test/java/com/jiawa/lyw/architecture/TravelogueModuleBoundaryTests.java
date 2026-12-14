package com.jiawa.lyw.architecture;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class TravelogueModuleBoundaryTests {
    @Test void travelogueDoesNotDependOnCommunityInternals() {
        var classes = new ClassFileImporter().withImportOption(com.tngtech.archunit.core.importer.ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("com.jiawa.lyw");
        noClasses().that().resideInAPackage("..travelogue..")
                .should().dependOnClassesThat().resideInAnyPackage("com.jiawa.lyw.mapper..", "com.jiawa.lyw.service..")
                .check(classes);
    }
}
