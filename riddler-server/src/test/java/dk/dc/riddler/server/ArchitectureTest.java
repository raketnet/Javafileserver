package dk.dc.riddler.server;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

@AnalyzeClasses(packages = "dk.dc.riddler", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {
    @ArchTest static final ArchRule coreIsIndependent = noClasses()
            .that().resideInAPackage("..core..")
            .should().dependOnClassesThat().resideInAnyPackage("..spi..", "..service..",
                    "..server..", "..filesystem..", "..postgres..", "..composed..", "io.javalin..", "java.sql..");

    @ArchTest static final ArchRule serviceIsIndependent = noClasses()
            .that().resideInAPackage("..service..")
            .should().dependOnClassesThat().resideInAnyPackage("..server..", "..filesystem..",
                    "..postgres..", "..composed..", "..spi..", "io.javalin..", "java.sql..");

    @ArchTest static final ArchRule serverUsesPorts = noClasses()
            .that().resideInAPackage("..server..")
            .should().dependOnClassesThat().resideInAnyPackage("dk.dc.riddler.filesystem..",
                    "dk.dc.riddler.postgres..", "dk.dc.riddler.composed..");

    @ArchTest static final ArchRule pluginsAreIndependent = noClasses()
            .that().resideInAPackage("dk.dc.riddler.filesystem..")
            .should().dependOnClassesThat().resideInAnyPackage("dk.dc.riddler.postgres..", "..server..", "..service..", "..composed..");

    @ArchTest static final ArchRule postgresIsIndependent = noClasses()
            .that().resideInAPackage("dk.dc.riddler.postgres..")
            .should().dependOnClassesThat().resideInAnyPackage("dk.dc.riddler.filesystem..", "..server..", "..service..");

    @ArchTest static final ArchRule compositionDoesNotDependOnServer = noClasses()
            .that().resideInAPackage("dk.dc.riddler.composed..")
            .should().dependOnClassesThat().resideInAnyPackage("..server..", "io.javalin..");

    @ArchTest static final ArchRule casCollaboratorsAreInternal = classes()
            .that().haveFullyQualifiedName("dk.dc.riddler.service.ContentVerifier")
            .or().haveFullyQualifiedName("dk.dc.riddler.service.ReaderLeaseManager")
            .or().haveFullyQualifiedName("dk.dc.riddler.service.UploadPublication")
            .or().haveFullyQualifiedName("dk.dc.riddler.service.CleanupProcessor")
            .should().notBePublic();

    @ArchTest static final ArchRule telemetryImplementationIsIsolated = noClasses()
            .that().resideInAnyPackage("..core..", "..service..", "..spi..", "..postgres..", "..filesystem..", "..server..")
            .should().dependOnClassesThat().resideInAnyPackage("io.micrometer..", "io.prometheus..");

    @ArchTest static final ArchRule s3SdkIsIsolated = noClasses()
            .that().resideInAnyPackage("dk.dc.riddler.core..", "dk.dc.riddler.spi..",
                    "dk.dc.riddler.service..", "dk.dc.riddler.server..", "dk.dc.riddler.composed..",
                    "dk.dc.riddler.filesystem..", "dk.dc.riddler.postgres..")
            .should().dependOnClassesThat().resideInAnyPackage("software.amazon.awssdk..");

    @ArchTest static final ArchRule s3AdapterIsIndependent = noClasses()
            .that().resideInAPackage("dk.dc.riddler.s3..")
            .should().dependOnClassesThat().resideInAnyPackage("dk.dc.riddler.filesystem..",
                    "dk.dc.riddler.postgres..", "dk.dc.riddler.server..", "dk.dc.riddler.service..",
                    "dk.dc.riddler.composed..", "dk.dc.riddler.spi..");

    @ArchTest static final ArchRule onlyCompositionUsesS3Adapter = noClasses()
            .that().resideInAnyPackage("dk.dc.riddler.core..", "dk.dc.riddler.spi..",
                    "dk.dc.riddler.service..", "dk.dc.riddler.server..",
                    "dk.dc.riddler.filesystem..", "dk.dc.riddler.postgres..")
            .should().dependOnClassesThat().resideInAPackage("dk.dc.riddler.s3..");

    @ArchTest static final ArchRule joseImplementationIsIsolated = noClasses()
            .that().resideOutsideOfPackage("dk.dc.riddler.security.jwt..")
            .should().dependOnClassesThat().resideInAnyPackage("com.nimbusds..");

    @ArchTest static final ArchRule jwtAdapterIsIndependent = noClasses()
            .that().resideInAPackage("dk.dc.riddler.security.jwt..")
            .should().dependOnClassesThat().resideInAnyPackage("dk.dc.riddler.server..",
                    "dk.dc.riddler.spi..", "dk.dc.riddler.filesystem..",
                    "dk.dc.riddler.postgres..", "dk.dc.riddler.composed..",
                    "dk.dc.riddler.s3..", "io.javalin..");

    @ArchTest static final ArchRule onlyServerCompositionUsesJwtAdapter = noClasses()
            .that().resideOutsideOfPackages("dk.dc.riddler.security.jwt..", "dk.dc.riddler.server.lifecycle..")
            .should().dependOnClassesThat().resideInAPackage("dk.dc.riddler.security.jwt..");

    @ArchTest static final ArchRule storageAdaptersDoNotObserveHttp = noClasses()
            .that().resideInAnyPackage("dk.dc.riddler.filesystem..", "dk.dc.riddler.postgres..",
                    "dk.dc.riddler.s3..", "dk.dc.riddler.service..")
            .should().dependOnClassesThat().haveNameMatching("dk\\.dc\\.riddler\\.core\\.HttpTelemetry.*");

    @ArchTest static final ArchRule httpResponseHelpersAreInternal = classes()
            .that().haveFullyQualifiedName("dk.dc.riddler.server.http.FileHttpResponses")
            .should().notBePublic();

    @ArchTest static final ArchRule coreDoesNotDependOnProcessingAdapters = noClasses()
            .that().resideInAPackage("dk.dc.riddler.core..")
            .should().dependOnClassesThat().resideInAnyPackage("dk.dc.riddler.processing..",
                    "dk.dc.riddler.parser..", "org.apache.tika..", "org.apache.poi..", "org.apache.pdfbox..");

    @ArchTest static final ArchRule noCycles = slices()
            .matching("dk.dc.riddler.(*)..").should().beFreeOfCycles();
}
