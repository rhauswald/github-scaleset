package io.github.rhauswald.scalesets.architecturetests;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// The compiled main classes of one project of the reactor, read from its target/classes.
record MainCodeOfAProject(String folder, Path compiledClasses) {

    static final MainCodeOfAProject CONTRACT = named("scale-sets/api");
    static final MainCodeOfAProject GITHUB_CLIENT = named("scale-sets/github");
    static final MainCodeOfAProject MADE_UP_GITHUB = named("scale-sets/in-memory-stub");
    static final MainCodeOfAProject LISTENER = named("listener");

    static final List<MainCodeOfAProject> ALL = List.of(CONTRACT, GITHUB_CLIENT, MADE_UP_GITHUB, LISTENER);

    private static MainCodeOfAProject named(String folder) {
        Path projects = Path.of(System.getProperty("folderOfTheProjects", ".."));
        return new MainCodeOfAProject(folder, projects.resolve(folder).resolve("target/classes").normalize());
    }

    static JavaClasses classesOf(Collection<MainCodeOfAProject> projects) {
        for (MainCodeOfAProject project : projects) {
            project.requireCompiledClasses();
        }
        return new ClassFileImporter()
                .withImportOption(location -> !location.contains("module-info"))
                .importPaths(projects.stream().map(MainCodeOfAProject::compiledClasses).toList());
    }

    static JavaClasses classesOf(MainCodeOfAProject project) {
        return classesOf(List.of(project));
    }

    static List<MainCodeOfAProject> allBut(MainCodeOfAProject left) {
        return ALL.stream().filter(project -> !project.equals(left)).toList();
    }

    static DescribedPredicate<JavaClass> belongingTo(MainCodeOfAProject project) {
        Set<String> names = classesOf(project).stream().map(JavaClass::getName).collect(Collectors.toSet());
        // An array of a project's class belongs to it too: enums keep their values in one.
        return DescribedPredicate.describe("belong to " + project.folder(),
                javaClass -> names.contains(javaClass.getBaseComponentType().getName()));
    }

    // A rule over an empty set of classes would pass without having looked at anything.
    private void requireCompiledClasses() {
        try (Stream<Path> files = Files.walk(compiledClasses)) {
            if (files.noneMatch(file -> file.toString().endsWith(".class")
                    && !file.getFileName().toString().equals("module-info.class"))) {
                throw new IllegalStateException("No compiled classes of " + folder + " are in " + compiledClasses
                        + ".");
            }
        } catch (IOException e) {
            throw new IllegalStateException("The compiled classes of " + folder + " are not in " + compiledClasses
                    + "; the reactor has to build that project before this one.", e);
        }
    }
}
