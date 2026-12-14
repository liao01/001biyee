package com.jiawa.lyw.architecture;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.CompositeArchRule;

import java.util.List;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.type;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 审核、发现、推荐、地点、运营和实际执行模块的边界（AGENTS.md：其他模块不直接依赖某个模块的内部
 * Mapper、数据库对象或实现类，跨模块协作使用正式应用接口或领域事件）。
 */
@AnalyzeClasses(packages = "com.jiawa.lyw", importOptions = ImportOption.DoNotIncludeTests.class)
class SupportingModuleBoundaryTests {
    private static final List<String> MODULES = List.of(
            "moderation", "discovery", "recommendation", "location", "operations", "itineraryexecution");

    /** 社区模块对外发布的领域事件；订阅它不算依赖社区实现。 */
    private static final DescribedPredicate<JavaClass> COMMUNITY_INTERNALS =
            resideInAnyPackage("com.jiawa.lyw.service..", "com.jiawa.lyw.mapper..", "com.jiawa.lyw.domain..")
                    .and(DescribedPredicate.not(type(com.jiawa.lyw.service.PublicPostDeleted.class)))
                    .as("community services, mappers or database objects");

    @ArchTest
    static final ArchRule infrastructureStaysInsideItsModule = CompositeArchRule.of(MODULES.stream()
            .map(module -> noClasses()
                    .that().resideOutsideOfPackage("com.jiawa.lyw." + module + "..")
                    .should().dependOnClassesThat().resideInAPackage("com.jiawa.lyw." + module + ".infrastructure..")
                    .as("only " + module + " uses its own infrastructure"))
            .map(ArchRule.class::cast).toList());

    @ArchTest
    static final ArchRule modulesUseCommunityOnlyThroughPortsAndEvents = CompositeArchRule.of(MODULES.stream()
            .map(module -> noClasses()
                    .that().resideInAPackage("com.jiawa.lyw." + module + "..")
                    .should().dependOnClassesThat(COMMUNITY_INTERNALS)
                    .as(module + " reaches community content only through its own ports or published events"))
            .map(ArchRule.class::cast).toList());
}
