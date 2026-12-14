package com.jiawa.lyw.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

@AnalyzeClasses(packages = "com.jiawa.lyw", importOptions = ImportOption.DoNotIncludeTests.class)
class ItineraryCollaborationModuleBoundaryTests {
    @ArchTest
    static final ArchRule collaborationDoesNotUseItineraryInfrastructure = noClasses()
            .that().resideInAPackage("..itinerarycollaboration..")
            .should().dependOnClassesThat().resideInAPackage("..itinerary.infrastructure..");

    @ArchTest
    static final ArchRule collaborationDoesNotUseIdentityInfrastructure = noClasses()
            .that().resideInAPackage("..itinerarycollaboration..")
            .should().dependOnClassesThat().resideInAPackage("..identity.infrastructure..");

    @ArchTest
    static final ArchRule itineraryDoesNotUseCollaborationInfrastructure = noClasses()
            .that().resideInAPackage("..itinerary..")
            .should().dependOnClassesThat().resideInAPackage("..itinerarycollaboration.infrastructure..");

    @ArchTest
    static final ArchRule collaborationControllersDoNotResolveRoles = noClasses()
            .that().resideInAPackage("..itinerarycollaboration.api..")
            .should().dependOnClassesThat().haveFullyQualifiedName(
                    "com.jiawa.lyw.itinerary.application.ItineraryMemberAccessResolver"
            );

    @ArchTest
    static final ArchRule collaborationDomainIsFrameworkIndependent = classes()
            .that().resideInAPackage("..itinerarycollaboration.domain..")
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage("java..", "..itinerarycollaboration.domain..");
}
