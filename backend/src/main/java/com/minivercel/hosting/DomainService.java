package com.minivercel.hosting;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Hashtable;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.InitialDirContext;

import com.minivercel.common.ApiException;
import com.minivercel.config.AppProperties;
import com.minivercel.deployment.Deployment;
import com.minivercel.deployment.DeploymentRepository;
import com.minivercel.deployment.Domain;
import com.minivercel.deployment.DomainRepository;
import com.minivercel.deployment.DomainType;
import com.minivercel.project.Project;
import com.minivercel.project.ProjectService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Custom domains. A domain serves the project's production deployment once the owner proves
 * control of it with a DNS TXT record, so nobody can attach a domain they do not own.
 */
@Service
public class DomainService {

	private static final Logger log = LoggerFactory.getLogger(DomainService.class);

	private static final Pattern HOSTNAME = Pattern
		.compile("^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z][a-z0-9-]{0,61}[a-z0-9]$");

	private static final int MAX_PER_PROJECT = 20;

	public static final String TXT_PREFIX = "_minivercel.";

	private final DomainRepository domains;

	private final DeploymentRepository deployments;

	private final ProjectService projects;

	private final HostingService hosting;

	private final AppProperties properties;

	private final SecureRandom random = new SecureRandom();

	public DomainService(DomainRepository domains, DeploymentRepository deployments, ProjectService projects,
			HostingService hosting, AppProperties properties) {
		this.domains = domains;
		this.deployments = deployments;
		this.projects = projects;
		this.hosting = hosting;
		this.properties = properties;
	}

	public record DomainResponse(UUID id, String hostname, String type, String url, boolean verified,
			String branch, Verification verification, Instant createdAt) {
	}

	/** What to publish in DNS: route traffic here, and prove ownership. */
	public record Verification(String txtName, String txtValue, String cnameTarget) {
	}

	@Transactional(readOnly = true)
	public List<DomainResponse> list(UUID userId, UUID projectId) {
		Project project = projects.require(userId, projectId);
		List<DomainResponse> result = new ArrayList<>();
		domains.findByProjectIdAndType(projectId, DomainType.PRODUCTION).map(d -> toResponse(d, project)).ifPresent(result::add);
		domains.findByProjectIdAndTypeOrderByCreatedAt(projectId, DomainType.CUSTOM).forEach(d -> result.add(toResponse(d, project)));
		domains.findByProjectIdAndTypeOrderByCreatedAt(projectId, DomainType.BRANCH).forEach(d -> result.add(toResponse(d, project)));
		return result;
	}

	@Transactional
	public DomainResponse add(UUID userId, UUID projectId, String rawHostname) {
		Project project = projects.require(userId, projectId);
		String hostname = normalize(rawHostname);
		if (hostname.equals(properties.hosting().baseDomain()) || hostname.endsWith("." + properties.hosting().baseDomain())) {
			throw ApiException.badRequest("Subdomains of " + properties.hosting().baseDomain()
					+ " are assigned automatically; add a domain you own");
		}
		if (domains.existsByHostname(hostname)) {
			throw ApiException.conflict(hostname + " is already in use by a project");
		}
		if (domains.findByProjectIdAndTypeOrderByCreatedAt(projectId, DomainType.CUSTOM).size() >= MAX_PER_PROJECT) {
			throw ApiException.conflict("A project can have at most " + MAX_PER_PROJECT + " custom domains");
		}
		Deployment production = project.getProductionDeploymentId() == null ? null
				: deployments.findById(project.getProductionDeploymentId()).orElse(null);
		byte[] bytes = new byte[16];
		random.nextBytes(bytes);
		String token = "mv-verify-" + HexFormat.of().formatHex(bytes);
		boolean verified = !properties.hosting().verifiesDomains();
		Domain domain = domains.save(Domain.custom(project, production, hostname, token, verified));
		log.info("User {} added domain {} to project {} (verified: {})", userId, hostname, projectId, verified);
		return toResponse(domain, project);
	}

	/** Looks up the TXT record; on success the domain starts serving production. */
	@Transactional
	public DomainResponse verify(UUID userId, UUID projectId, UUID domainId) {
		Project project = projects.require(userId, projectId);
		Domain domain = requireCustom(projectId, domainId);
		if (!domain.isVerified()) {
			List<String> records = txtRecords(TXT_PREFIX + domain.getHostname());
			if (!records.contains(domain.getVerificationToken())) {
				throw ApiException.conflict("TXT record " + TXT_PREFIX + domain.getHostname()
						+ " was not found or does not match yet. DNS changes can take a few minutes.");
			}
			domain.markVerified();
			log.info("Domain {} verified for project {}", domain.getHostname(), projectId);
		}
		return toResponse(domain, project);
	}

	@Transactional
	public void remove(UUID userId, UUID projectId, UUID domainId) {
		projects.require(userId, projectId);
		domains.delete(requireCustom(projectId, domainId));
	}

	private Domain requireCustom(UUID projectId, UUID domainId) {
		return domains.findById(domainId)
			.filter(d -> d.getProject().getId().equals(projectId) && d.getType() == DomainType.CUSTOM)
			.orElseThrow(() -> ApiException.notFound("Domain"));
	}

	private DomainResponse toResponse(Domain domain, Project project) {
		Verification verification = domain.getType() != DomainType.CUSTOM ? null
				: new Verification(TXT_PREFIX + domain.getHostname(), domain.getVerificationToken(),
						properties.hosting().hostnameFor(project.getSlug()));
		return new DomainResponse(domain.getId(), domain.getHostname(), domain.getType().name(),
				hosting.urlForHostname(domain.getHostname()), domain.isVerified(), domain.getBranch(), verification,
				domain.getCreatedAt());
	}

	static String normalize(String raw) {
		if (raw == null) {
			throw ApiException.badRequest("Domain is required");
		}
		String hostname = raw.trim().toLowerCase(Locale.ROOT).replaceFirst("^https?://", "").replaceAll("/.*$", "");
		if (hostname.endsWith(".")) {
			hostname = hostname.substring(0, hostname.length() - 1);
		}
		if (!HOSTNAME.matcher(hostname).matches()) {
			throw ApiException.badRequest("Enter a valid domain name, such as www.example.com");
		}
		return hostname;
	}

	/** TXT values for a name, using the JDK's DNS client. Empty when the name has none. */
	List<String> txtRecords(String name) {
		Hashtable<String, String> env = new Hashtable<>();
		env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
		env.put("com.sun.jndi.dns.timeout.initial", "2000");
		env.put("com.sun.jndi.dns.timeout.retries", "2");
		List<String> values = new ArrayList<>();
		try {
			InitialDirContext context = new InitialDirContext(env);
			try {
				Attributes attributes = context.getAttributes(name, new String[] { "TXT" });
				Attribute txt = attributes.get("TXT");
				if (txt != null) {
					NamingEnumeration<?> all = txt.getAll();
					while (all.hasMore()) {
						values.add(all.next().toString().replace("\"", "").trim());
					}
				}
			}
			finally {
				context.close();
			}
		}
		catch (NamingException ex) {
			log.debug("TXT lookup for {} failed: {}", name, ex.getMessage());
		}
		return values;
	}

}
