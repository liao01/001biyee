package com.jiawa.lyw.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** 防止预订参考适配器、供应商字段或基础设施实现渗入行程核心。 */
@AnalyzeClasses(packages = "com.jiawa.lyw", importOptions = ImportOption.DoNotIncludeTests.class)
class BookingReferenceModuleBoundaryTests {
    @ArchTest
    static final ArchRule bookingReferenceDoesNotDependOnItineraryInfrastructure = noClasses()
            .that().resideInAPackage("..bookingreference..")
            .should().dependOnClassesThat().resideInAPackage("..itinerary.infrastructure..");

    @ArchTest
    static final ArchRule bookingReferenceDoesNotDependOnMapInfrastructure = noClasses()
            .that().resideInAPackage("..bookingreference..")
            .should().dependOnClassesThat().resideInAPackage("..itinerarymap.infrastructure..");

    @ArchTest
    static final ArchRule providerDtosStayInsideBookingProviderAdapter = noClasses()
            .that().resideOutsideOfPackage("..bookingreference.infrastructure.provider..")
            .should().dependOnClassesThat().resideInAPackage("..bookingreference.infrastructure.provider.dto..");

    @ArchTest
    static final ArchRule bookingReferenceDomainIsFrameworkIndependent = classes()
            .that().resideInAPackage("..bookingreference.domain..")
            .should().onlyDependOnClassesThat()
            .resideInAnyPackage("java..", "..bookingreference.domain..");
}
