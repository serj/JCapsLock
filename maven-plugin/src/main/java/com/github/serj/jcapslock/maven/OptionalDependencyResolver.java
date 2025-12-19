package com.github.serj.jcapslock.maven;

import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.apache.maven.artifact.resolver.ArtifactResolutionRequest;
import org.apache.maven.artifact.resolver.ArtifactResolutionResult;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Dependency;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectBuilder;
import org.apache.maven.project.ProjectBuildingRequest;
import org.apache.maven.project.ProjectBuildingResult;
import org.apache.maven.repository.RepositorySystem;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.github.serj.jcapslock.util.JavaUtils;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves optional dependencies that aren't included in Maven's standard dependency resolution.
 * Also resolves transitive dependencies of optional dependencies.
 */
public class OptionalDependencyResolver {

    private static final String MAVEN_CENTRAL = "https://repo1.maven.org/maven2";
    private static final String USER_AGENT = "JavaCapsLock Maven Plugin";

    private final Log log;
    private final String localRepositoryPath;
    private final List<String> remoteRepositories;
    private final Map<String, List<OptionalDependency>> pomCache;
    private final Map<String, List<File>> jarCache;
    private final Duration timeout;
    private final ProjectBuilder projectBuilder;
    private final RepositorySystem repositorySystem;
    private final MavenSession session;
    private final HttpClient httpClient;

    /**
     * Constructor with all required Maven components.
     */
    public OptionalDependencyResolver(Log log, List<String> remoteRepositories,
                                     int timeout, ProjectBuilder projectBuilder,
                                     RepositorySystem repositorySystem, MavenSession session) {
        this.log = log;
        
        // Ensure local repository path is never null
        String basedir = session.getLocalRepository() != null 
            ? session.getLocalRepository().getBasedir() 
            : null;
        
        if (basedir == null) {
            throw new IllegalArgumentException("Local repository path cannot be determined from Maven session");
        }
        
        this.localRepositoryPath = basedir;
        // If no remote repositories provided, default to Maven Central
        this.remoteRepositories = remoteRepositories.isEmpty() ? List.of(MAVEN_CENTRAL) : remoteRepositories;
        this.pomCache = new ConcurrentHashMap<>();
        this.jarCache = new ConcurrentHashMap<>();
        this.timeout = Duration.ofMillis(timeout);
        this.projectBuilder = projectBuilder;
        this.repositorySystem = repositorySystem;
        this.session = session;
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(this.timeout)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    }

    /**
     * Get optional dependency metadata without downloading JARs.
     * Used for display purposes in dependency tree.
     */
    public List<OptionalDependency> getOptionalDependencyMetadata(Artifact artifact) {
        if (artifact == null) {
            return Collections.emptyList();
        }
        String cacheKey = formatArtifact(artifact);
        return pomCache.computeIfAbsent(cacheKey, k -> fetchOptionalDependencies(artifact));
    }

    /**
     * Resolve optional dependencies for an artifact, downloading JARs and their transitive dependencies.
     */
    public List<File> resolveOptionalDependencies(Artifact artifact) {
        if (artifact == null) {
            return Collections.emptyList();
        }

        String cacheKey = formatArtifact(artifact);
        return jarCache.computeIfAbsent(cacheKey, k -> {
            List<File> jarFiles = new ArrayList<>();
            List<OptionalDependency> optionalDeps = getOptionalDependencyMetadata(artifact);

            if (optionalDeps.isEmpty()) {
                return jarFiles;
            }

            log.debug("Resolving " + optionalDeps.size() + " optional dependencies for " + cacheKey);

            for (OptionalDependency optDep : optionalDeps) {
                try {
                    jarFiles.addAll(resolveArtifactWithTransitives(optDep));
                } catch (Exception e) {
                    log.warn("Failed to resolve optional dependency " + formatArtifact(optDep) + ": " + e.getMessage());
                }
            }

            log.info("Resolved " + jarFiles.size() + " JARs (including transitives) for " +
                     optionalDeps.size() + " optional dependencies of " + cacheKey);
            return jarFiles;
        });
    }

    /**
     * Resolve an artifact and its transitive dependencies.
     */
    private List<File> resolveArtifactWithTransitives(OptionalDependency optDep) {
        if (optDep.version() == null || optDep.version().isEmpty()) {
            log.debug("Cannot resolve optional dependency without version: " + formatArtifact(optDep));
            return Collections.emptyList();
        }

        Artifact depArtifact = createArtifact(optDep.groupId(), optDep.artifactId(), optDep.version());

        // Create resolution request with transitive resolution enabled
        ArtifactResolutionRequest request = new ArtifactResolutionRequest()
            .setArtifact(depArtifact)
            .setLocalRepository(session.getLocalRepository())
            .setRemoteRepositories(session.getCurrentProject().getRemoteArtifactRepositories())
            .setResolveTransitively(true);

        try {
            ArtifactResolutionResult result = repositorySystem.resolve(request);
            if (result.isSuccess()) {
                return result.getArtifacts().stream()
                    .map(Artifact::getFile)
                    .filter(Objects::nonNull)
                    .filter(File::exists)
                    .toList();
            }
        } catch (Exception e) {
            log.debug("Maven resolution failed for " + formatArtifact(optDep) + ", trying direct download: " + e.getMessage());
        }

        // Fallback to direct download without transitives
        File jarFile = downloadJarDirectly(optDep);
        return jarFile != null ? List.of(jarFile) : Collections.emptyList();
    }

    /**
     * Direct download fallback for when Maven resolution fails.
     * This method attempts to download the JAR file directly from remote repositories
     * when the standard Maven resolution process doesn't work (e.g., for optional dependencies).
     * 
     * @param optDep The optional dependency to download
     * @return The downloaded JAR file, or null if download fails from all repositories
     */
    private File downloadJarDirectly(OptionalDependency optDep) {
        String relativePath = JavaUtils.getArtifactPath(optDep.groupId(), optDep.artifactId(), optDep.version(), "jar");
        Path localPath = Path.of(localRepositoryPath, relativePath).normalize();
        if (!localPath.startsWith(Path.of(localRepositoryPath))) {
            log.warn("Skipping suspicious artifact path: " + relativePath);
            return null;
        }

        if (Files.exists(localPath)) {
            log.debug("Found in local repository: " + localPath);
            return localPath.toFile();
        }

        for (String repo : remoteRepositories) {
            String url = repo + (repo.endsWith("/") ? "" : "/") + relativePath;
            File downloaded = downloadFile(url, localPath);
            if (downloaded != null) {
                return downloaded;
            }
        }

        return null;
    }

    /**
     * Fetch optional dependency metadata for an artifact.
     */
    private List<OptionalDependency> fetchOptionalDependencies(Artifact artifact) {
        // Try strategies in order of preference
        List<OptionalDependency> result;

        // Strategy 1: Maven ProjectBuilder (best - resolves properties)
        result = fetchUsingProjectBuilder(artifact);
        if (!result.isEmpty()) {
            log.debug("Found optional dependencies using Maven ProjectBuilder");
            return result;
        }

        // Strategy 2: Local POM
        result = fetchFromLocalPom(artifact);
        if (!result.isEmpty()) {
            log.debug("Found optional dependencies from local POM");
            return result;
        }

        // Strategy 3: Remote POM
        result = fetchFromRemotePom(artifact);
        if (!result.isEmpty()) {
            log.debug("Found optional dependencies from remote POM");
            return result;
        }

        log.debug("No optional dependencies found for " + formatArtifact(artifact));
        return Collections.emptyList();
    }

    /**
     * Fetch optional dependencies using Maven's ProjectBuilder.
     */
    private List<OptionalDependency> fetchUsingProjectBuilder(Artifact artifact) {
        try {
            Artifact pomArtifact = repositorySystem.createProjectArtifact(
                artifact.getGroupId(), artifact.getArtifactId(), artifact.getVersion());

            ProjectBuildingRequest buildingRequest = session.getProjectBuildingRequest();
            ProjectBuildingResult buildResult = projectBuilder.build(pomArtifact, buildingRequest);
            MavenProject depProject = buildResult.getProject();

            return depProject.getDependencies().stream()
                .filter(Dependency::isOptional)
                .map(dep -> new OptionalDependency(dep.getGroupId(), dep.getArtifactId(), dep.getVersion()))
                .toList();
        } catch (Exception e) {
            log.debug("Failed to build project for " + formatArtifact(artifact) + ": " + e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Fetch optional dependencies from local POM file.
     */
    private List<OptionalDependency> fetchFromLocalPom(Artifact artifact) {
        Path pomPath = Path.of(localRepositoryPath,
            JavaUtils.getArtifactPath(artifact.getGroupId(), artifact.getArtifactId(), artifact.getVersion(), "pom")).normalize();
        if (!pomPath.startsWith(Path.of(localRepositoryPath))) {
            return Collections.emptyList();
        }

        if (Files.exists(pomPath)) {
            try {
                return parsePom(Files.newInputStream(pomPath));
            } catch (Exception e) {
                log.debug("Failed to parse local POM: " + e.getMessage());
            }
        }
        return Collections.emptyList();
    }

    /**
     * Fetch optional dependencies from remote repository POM.
     */
    private List<OptionalDependency> fetchFromRemotePom(Artifact artifact) {
        String pomPath = JavaUtils.getArtifactPath(artifact.getGroupId(), artifact.getArtifactId(), artifact.getVersion(), "pom");

        for (String repo : remoteRepositories) {
            String pomUrl = repo + (repo.endsWith("/") ? "" : "/") + pomPath;
            try {
                HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(pomUrl))
                    .timeout(timeout)
                    .header("User-Agent", USER_AGENT)
                    .GET()
                    .build();

                HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
                if (response.statusCode() == 200) {
                    try (InputStream is = response.body()) {
                        return parsePom(is);
                    }
                }
            } catch (Exception e) {
                log.debug("Failed to fetch POM from " + repo + ": " + e.getMessage());
            }
        }
        return Collections.emptyList();
    }

    /**
     * Creates a secure DocumentBuilder with XXE protections enabled.
     * Screw XML and all those design patterns below
     */
    @SuppressWarnings("HttpUrlsUsage") // These are XML feature URIs, not network URLs
    private static Document createSecureDocument(InputStream is) throws ParserConfigurationException, IOException, SAXException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.parse(is);
    }

    /**
     * Parse POM to extract optional dependencies.
     */
    private List<OptionalDependency> parsePom(InputStream is) {
        try {
            Document doc = createSecureDocument(is);

            List<OptionalDependency> result = new ArrayList<>();
            NodeList dependencies = doc.getElementsByTagName("dependency");

            for (int i = 0; i < dependencies.getLength(); i++) {
                Element dep = (Element) dependencies.item(i);
                NodeList optionalNodes = dep.getElementsByTagName("optional");

                if (optionalNodes.getLength() > 0 &&
                    "true".equalsIgnoreCase(optionalNodes.item(0).getTextContent())) {

                    String groupId = getTextContent(dep, "groupId");
                    String artifactId = getTextContent(dep, "artifactId");
                    String version = getTextContent(dep, "version");

                    if (groupId != null && artifactId != null) {
                        result.add(new OptionalDependency(groupId, artifactId, version));
                    }
                }
            }
            return result;
        } catch (Exception e) {
            log.debug("Failed to parse POM: " + e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Download file from URL to local path using HttpClient.
     */
    private File downloadFile(String url, Path targetPath) {
        try {
            log.debug("Attempting to download from: " + url);
            Files.createDirectories(targetPath.getParent());

            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(timeout)
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();

            HttpResponse<Path> response = httpClient.send(request,
                HttpResponse.BodyHandlers.ofFile(targetPath));

            if (response.statusCode() == 200) {
                log.debug("Successfully downloaded to: " + response.body());
                return response.body().toFile();
            }
            // Clean up partial download on failure
            Files.deleteIfExists(targetPath);
        } catch (Exception e) {
            log.debug("Download failed: " + e.getMessage());
        }
        return null;
    }

    /**
     * Get text content of a child element.
     */
    private String getTextContent(Element parent, String tagName) {
        NodeList nodes = parent.getElementsByTagName(tagName);
        return nodes.getLength() > 0 ? nodes.item(0).getTextContent().trim() : null;
    }

    /**
     * Create Maven artifact from coordinates.
     */
    private Artifact createArtifact(String groupId, String artifactId, String version) {
        return new DefaultArtifact(groupId, artifactId, version, "compile", "jar",
                                   null, new DefaultArtifactHandler("jar"));
    }

    private static String formatArtifact(Artifact artifact) {
        return JavaUtils.formatArtifact(artifact.getGroupId(), artifact.getArtifactId(), artifact.getVersion());
    }

    private static String formatArtifact(OptionalDependency dep) {
        return JavaUtils.formatArtifact(dep.groupId(), dep.artifactId(), dep.version());
    }

    /**
     * Represents an optional dependency.
     */
    public record OptionalDependency(String groupId, String artifactId, String version) {}
}