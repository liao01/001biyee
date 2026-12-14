package com.jiawa.lyw.architecture;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.core.domain.properties.HasName.Predicates.nameMatching;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 控制器与聊天模块的边界（AGENTS.md：控制器通过应用服务访问数据；跨模块协作使用正式应用接口）。
 */
@AnalyzeClasses(packages = "com.jiawa.lyw", importOptions = ImportOption.DoNotIncludeTests.class)
class ChatModuleBoundaryTests {
    private static final DescribedPredicate<JavaClass> CHAT_DATA =
            DescribedPredicate.describe("chat mappers or database objects",
                    nameMatching("com\\.jiawa\\.lyw\\.(mapper|domain)\\.Chat.*")::test);
    private static final DescribedPredicate<JavaClass> CHAT = resideInAnyPackage(
            "com.jiawa.lyw.controller.ai..", "com.jiawa.lyw.service.ai..", "com.jiawa.lyw.req.ai..",
            "com.jiawa.lyw.resp.ai..", "com.jiawa.lyw.assistant..", "com.jiawa.lyw.store..")
            .or(CHAT_DATA).as("chat module");

    @ArchTest
    static final ArchRule controllersUseServicesInsteadOfMappers = noClasses()
            .that().resideInAPackage("com.jiawa.lyw.controller..")
            .should().dependOnClassesThat().resideInAPackage("com.jiawa.lyw.mapper..")
            .because("控制器应通过应用服务访问数据");

    @ArchTest
    static final ArchRule chatDoesNotReadOtherDomainsDirectly = noClasses()
            .that(CHAT)
            .should().dependOnClassesThat(resideInAnyPackage("com.jiawa.lyw.mapper..", "com.jiawa.lyw.domain..")
                    .and(not(CHAT_DATA)))
            .because("聊天模块应通过应用接口获取其他领域的数据");

    @ArchTest
    static final ArchRule chatInternalsStayInsideChat = noClasses()
            .that(not(CHAT)).and().resideOutsideOfPackage("com.jiawa.lyw.config..")
            .should().dependOnClassesThat(resideInAnyPackage("com.jiawa.lyw.store..", "com.jiawa.lyw.service.ai..")
                    .or(CHAT_DATA))
            .because("其他业务应通过聊天模块的公开接口协作");
}
