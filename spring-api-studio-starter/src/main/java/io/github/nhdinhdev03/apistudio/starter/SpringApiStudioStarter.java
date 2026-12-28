package io.github.nhdinhdev03.apistudio.starter;

/**
 * Marker class for the {@code spring-api-studio-starter} artifact.
 *
 * <p>This starter aggregates {@code spring-api-studio-autoconfigure} with
 * container-agnostic {@code spring-webmvc} and {@code jackson-databind}
 * dependencies so Spring Boot 3 applications can run Spring API Studio on
 * Tomcat, Jetty, or Undertow without servlet-container conflicts.
 *
 * <p>Keeping a documented public entry type ensures {@code maven-javadoc-plugin}
 * produces a valid non-empty {@code -javadoc.jar} required by Maven Central Portal.
 */
public final class SpringApiStudioStarter {

    private SpringApiStudioStarter() {
        // Utility marker class; not intended to be instantiated.
    }
}
