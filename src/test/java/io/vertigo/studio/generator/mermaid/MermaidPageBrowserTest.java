/*
 * vertigo - application development platform
 *
 * Copyright (C) 2013-2026, Vertigo.io, team@vertigo.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.vertigo.studio.generator.mermaid;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.inject.Inject;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.assertions.PlaywrightAssertions;

import io.vertigo.commons.CommonsFeatures;
import io.vertigo.core.node.AutoCloseableNode;
import io.vertigo.core.node.component.di.DIInjector;
import io.vertigo.core.node.config.BootConfig;
import io.vertigo.core.node.config.NodeConfig;
import io.vertigo.core.plugins.resource.classpath.ClassPathResourceResolverPlugin;
import io.vertigo.studio.StudioFeatures;
import io.vertigo.studio.generator.GeneratorConfig;
import io.vertigo.studio.generator.GeneratorManager;
import io.vertigo.studio.notebook.Notebook;
import io.vertigo.studio.source.Source;
import io.vertigo.studio.source.SourceManager;

/**
 * Opens the generated mermaid page in Chromium : the diagram of a module and the diagram of a package are drawn, without error.
 * Run on demand, as the other UI tests of Vertigo : enabled by STUDIO_UI_TEST=true (env or system property).
 * The page loads its libraries from public CDNs : the tests are skipped when they are not reachable (offline).
 * Playwright downloads its Chromium on the first run.
 */
@EnabledIf("isEnabled") // run on demand
public final class MermaidPageBrowserTest {
	private static final String ENABLED_VARIABLE = "STUDIO_UI_TEST";
	private static final String CDN_URL = "https://cdn.jsdelivr.net/npm/vue@3.5.47/package.json";

	private static Playwright playwright;
	private static Browser browser;

	private AutoCloseableNode node;
	private BrowserContext context;
	private Page page;
	private final List<String> errors = new ArrayList<>();

	@Inject
	private SourceManager sourceManager;
	@Inject
	private GeneratorManager generatorManager;

	/**
	 * @return true if STUDIO_UI_TEST is true (env, else system property) : the tests are run
	 */
	static boolean isEnabled() {
		return Boolean.parseBoolean(Optional.ofNullable(System.getenv(ENABLED_VARIABLE))
				.orElseGet(() -> System.getProperty(ENABLED_VARIABLE)));
	}

	@BeforeAll
	static void startBrowser() {
		Assumptions.assumeTrue(isCdnReachable(), "The public CDNs loaded by the mermaid page are not reachable (offline) : skipped");
		playwright = Playwright.create();
		browser = playwright.chromium().launch();
		PlaywrightAssertions.setDefaultAssertionTimeout(20_000);
	}

	@AfterAll
	static void closeBrowser() {
		if (playwright != null) { // null when skipped
			playwright.close();
			playwright = null;
		}
	}

	@BeforeEach
	public void setUp() {
		node = new AutoCloseableNode(buildNodeConfig());
		DIInjector.injectMembers(this, node.getComponentSpace());
		context = browser.newContext(new Browser.NewContextOptions().setViewportSize(1600, 1000));
		context.setDefaultTimeout(20_000);
		page = context.newPage();
		page.onPageError(error -> errors.add("javascript error : " + error));
		page.onConsoleMessage(message -> {
			if ("error".equals(message.type())) {
				errors.add("console error : " + message.text());
			}
		});
	}

	@AfterEach
	public void tearDown() {
		if (context != null) {
			context.close();
		}
		if (node != null) {
			node.close();
		}
		Assertions.assertTrue(errors.isEmpty(), () -> String.join("\n", errors));
	}

	private static NodeConfig buildNodeConfig() {
		return NodeConfig.builder()
				.withBoot(BootConfig.builder()
						.withLocales("fr_FR")
						.addPlugin(ClassPathResourceResolverPlugin.class)
						.build())
				.addModule(new CommonsFeatures().build())
				.addModule(new StudioFeatures()
						.withSource()
						.withVertigoSource()
						.withGenerator()
						.withMermaidGenerator()
						.build())
				.build();
	}

	/**
	 * The project package is the parent of the feature : the page lists the module studio.
	 */
	@Test
	public void testModuleDiagram() {
		openGeneratedPage("io.vertigo");
		assertDiagramDrawn("studio", "Famille");
	}

	/**
	 * The project package holds the domain packages, without feature : the page lists the packages, their names have dots.
	 */
	@Test
	public void testPackageDiagram() {
		openGeneratedPage("io.vertigo.studio");
		assertDiagramDrawn("io.vertigo.studio.domain.car", "Car");
		assertDiagramDrawn("io.vertigo.studio.domain.famille", "Famille");
	}

	private void openGeneratedPage(final String projectPackageName) {
		final GeneratorConfig generatorConfig = GeneratorConfig.builder(projectPackageName)
				.withTargetGenDir("target/")
				.addProperty("mermaid", "true")
				.build();
		final Notebook notebook = sourceManager.read(List.of(Source.of("kpr", "io/vertigo/studio/source/vertigo/data/model.kpr")));
		generatorManager.generate(notebook, generatorConfig);

		final Path pagePath = Path.of("target/javagen/mermaid/mermaid-" + projectPackageName.replace('.', '-') + ".html");
		page.navigate(pagePath.toAbsolutePath().toUri().toString());
	}

	private void assertDiagramDrawn(final String panelName, final String className) {
		page.locator("aside.menu").getByText(panelName, new Locator.GetByTextOptions().setExact(true)).click();
		// the diagram of this panel replaces the previous one : one of its classes is drawn
		assertThat(page.locator("div.graph svg g.node").filter(new Locator.FilterOptions().setHasText(className)).first()).isVisible();
		// the diagram fills the panel, to zoom and pan in it
		Assertions.assertEquals(page.locator("div.graph").boundingBox().width, page.locator("div.graph svg").boundingBox().width, 1, panelName);
	}

	private static boolean isCdnReachable() {
		final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
		final HttpRequest request = HttpRequest.newBuilder(URI.create(CDN_URL))
				.timeout(Duration.ofSeconds(10))
				.method("HEAD", HttpRequest.BodyPublishers.noBody())
				.build();
		try {
			return httpClient.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
		} catch (final IOException e) {
			return false;
		} catch (final InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}
}
