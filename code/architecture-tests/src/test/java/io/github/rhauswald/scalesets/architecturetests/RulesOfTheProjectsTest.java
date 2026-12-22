package io.github.rhauswald.scalesets.architecturetests;

import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static io.github.rhauswald.scalesets.architecturetests.MainCodeOfAProject.CONTRACT;
import static io.github.rhauswald.scalesets.architecturetests.MainCodeOfAProject.GITHUB_CLIENT;
import static io.github.rhauswald.scalesets.architecturetests.MainCodeOfAProject.LISTENER;
import static io.github.rhauswald.scalesets.architecturetests.MainCodeOfAProject.MADE_UP_GITHUB;
import static io.github.rhauswald.scalesets.architecturetests.MainCodeOfAProject.allBut;
import static io.github.rhauswald.scalesets.architecturetests.MainCodeOfAProject.belongingTo;
import static io.github.rhauswald.scalesets.architecturetests.MainCodeOfAProject.classesOf;

// What keeps the projects apart: the main code only, not the tests.
class RulesOfTheProjectsTest {

    @Test
    void theContractUsesOnlyJavaItselfAndNamesNoTechnology() {
        classes().should().onlyDependOnClassesThat(resideInAPackage("java..").or(belongingTo(CONTRACT)))
                .because("the contract names no technology and knows nobody")
                .check(classesOf(CONTRACT));
    }

    @Test
    void theListenerKnowsOnlyTheContract() {
        classes().should().onlyDependOnClassesThat(resideInAPackage("java..").or(belongingTo(CONTRACT))
                        .or(belongingTo(LISTENER)))
                .because("the listener works with any implementation of the contract, the made-up GitHub included")
                .check(classesOf(LISTENER));
    }

    @Test
    void theMadeUpGitHubKnowsOnlyTheContract() {
        classes().should().onlyDependOnClassesThat(resideInAPackage("java..").or(belongingTo(CONTRACT))
                        .or(belongingTo(MADE_UP_GITHUB)))
                .because("the made-up GitHub stands in for any implementation and uses none")
                .check(classesOf(MADE_UP_GITHUB));
    }

    @Test
    void onlyTheGitHubClientSpeaksHttpAndJson() {
        noClasses().should().dependOnClassesThat().resideInAnyPackage("java.net.http..", "tools.jackson..")
                .because("HTTP and JSON are the technology of the GitHub client alone")
                .check(classesOf(allBut(GITHUB_CLIENT)));
    }

    @Test
    void theGitHubClientKnowsNeitherTheListenerNorTheMadeUpGitHub() {
        noClasses().should().dependOnClassesThat(belongingTo(LISTENER).or(belongingTo(MADE_UP_GITHUB)))
                .because("what sits behind the contract knows only the contract")
                .check(classesOf(GITHUB_CLIENT));
    }
}
