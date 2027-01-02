import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import org.gradle.api.publish.maven.tasks.PublishToMavenRepository

plugins {
	kotlin("jvm") version "2.3.20"
	`maven-publish`
}

group = "io.github.team-sneakymouse"

val sneakyVariablesVersion = "2026.12.16-140bdd9042e1"
val sneakyEconomyVersion = "2026.12.24-1d2beb5edec3"
val sneakyDbVersion = "2026.11.20-cedce276a7da"

version =
	providers.exec {
		workingDir(rootDir)
		commandLine("git", "show", "-s", "--format=%ct:%h", "--abbrev=12", "HEAD")
	}.standardOutput.asText.map { commit ->
		val (timestamp, hash) = commit.trim().split(":", limit = 2)
		val date =
			DateTimeFormatter.ofPattern("yyyy.MM.dd").withZone(ZoneOffset.UTC)
				.format(Instant.ofEpochSecond(timestamp.toLong()))
		"$date-$hash"
	}.get()

repositories {
	maven {
		url = uri("https://plugins.gradle.org/m2/")
	}
	maven {
		url = uri("https://repo.extendedclip.com/content/repositories/placeholderapi/")
	}
	mavenCentral()
	maven("https://repo.papermc.io/repository/maven-public/")
	maven("https://maven.sneakyrp.com/sneakymouse")
	maven("https://maven.playpro.com")
	maven("https://maven.enginehub.org/repo/")
}

dependencies {
	implementation("org.jetbrains.kotlin:kotlin-stdlib:2.3.20")
	compileOnly("io.papermc.paper:paper-api:26.2.build.121-stable")
	compileOnly("me.clip:placeholderapi:2.11.5")
	// NPC Screens 3: hides the player's inventory under the hub art by packets (same as SneakyRoamin)
	compileOnly("io.netty:netty-transport:4.2.15.Final")
	compileOnly("net.coreprotect:coreprotect:22.4") { isTransitive = false }
	compileOnly("io.github.team-sneakymouse:magicspells:2026.11.08-eca39854a666") {
		isTransitive = false
	}
	compileOnly("io.github.team-sneakymouse:sneakyitems:2026.12.24-7fcb61d5d871")
	compileOnly("io.github.team-sneakymouse:sneakyutils:2026.11.28-589857918c9b")
	// Shops: purchases go on a carried pony credit card (SneakyMobile's DebtApi, the one debt ledger), and sales are named; optional at runtime
	compileOnly("io.github.team-sneakymouse:sneakymobile:2026.12.28-f0350ebe7a08") { isTransitive = false }
	compileOnly("io.github.team-sneakymouse:sneakyvariables:$sneakyVariablesVersion")
	// All money goes through SneakyEconomy (required at runtime); the build compiles against its API only
	compileOnly("io.github.team-sneakymouse:sneakyeconomy-api:$sneakyEconomyVersion")
	// NPC content comes from PostgreSQL through SneakyDB (required at runtime)
	compileOnly("io.github.team-sneakymouse:sneakydb-api:$sneakyDbVersion")
	// WalletScreen, the service that opens the wallet page from /char and from purses
	compileOnly("io.github.team-sneakymouse:sneakycharactermanager-paper:2026.12.16-81967ead90a3") { isTransitive = false }
	// the Duel Disks' card bonuses and which district somebody is in; both optional at runtime
	compileOnly("io.github.team-sneakymouse:sneakycardgames:2026.12.25-5522f1e0e3da") { isTransitive = false }
	compileOnly("io.github.team-sneakymouse:sneakyplots:2026.12.25-8504e5a5cdf4") { isTransitive = false }
	// Dragon Coin items and the presents they go in when bought as a gift; both optional at runtime
	compileOnly("io.github.team-sneakymouse:sneakydragoncoins:2026.12.26-9b71be15de51") { isTransitive = false }
	compileOnly("io.github.team-sneakymouse:sneakychristmas:2026.12.28-63372e39c1d0") { isTransitive = false }
	// quests that ask for a Sneakymon; optional at runtime
	compileOnly("io.github.team-sneakymouse:sneakysneakymon:2026.12.25-30bdb625f88d") { isTransitive = false }
	// the list of tracked quests; optional at runtime
	compileOnly("io.github.team-sneakymouse:sneakyhud:2027.01.02-43732ded404b") { isTransitive = false }
	// ranks in Bulk Pricing and Friendly Neighborhood Peasant; optional at runtime
	compileOnly("io.github.team-sneakymouse:sneakyleveling:2026.12.28-0cba06d82e16") { isTransitive = false }
	// beans of the day; optional at runtime
	compileOnly("io.github.team-sneakymouse:sneakydrugs:2026.12.28-8512e2fbcc47") { isTransitive = false }
	// past issues, and who is in the news; optional at runtime
	compileOnly("io.github.team-sneakymouse:sneakygossipgirl:2026.12.26-7838d39823b2") { isTransitive = false }
	// whose key opens the district; optional at runtime
	compileOnly("io.github.team-sneakymouse:sneakypowersystems:2026.12.28-9b9fc1b78c75") { isTransitive = false }
	testImplementation(kotlin("test"))
	// purchases and quest flags run against a mock player and inventory
	testImplementation("org.mockbukkit.mockbukkit:mockbukkit-v26.2:4.117.0")
	// money rules run against an in-memory stand-in for the economy (FakeEconomy)
	testImplementation("io.github.team-sneakymouse:sneakyeconomy-api:$sneakyEconomyVersion")
	// the migration and the SQL run on a real PostgreSQL that the test run starts itself, without Docker
	testImplementation("io.github.team-sneakymouse:sneakydb-api:$sneakyDbVersion")
	testImplementation(enforcedPlatform("io.zonky.test.postgres:embedded-postgres-binaries-bom:16.4.0"))
	testImplementation("io.zonky.test:embedded-postgres:2.0.7")
	testCompileOnly("io.papermc.paper:paper-api:26.2.build.121-stable")
	testCompileOnly("io.github.team-sneakymouse:magicspells:2026.11.08-eca39854a666") {
		isTransitive = false
	}
	testCompileOnly("io.github.team-sneakymouse:sneakyitems:2026.12.24-7fcb61d5d871")
	testImplementation("io.github.team-sneakymouse:sneakyvariables:$sneakyVariablesVersion") { isTransitive = false }
	testRuntimeOnly("io.papermc.paper:paper-api:26.2.build.121-stable")
	testRuntimeOnly("io.github.team-sneakymouse:magicspells:2026.11.08-eca39854a666") {
		isTransitive = false
	}
	testRuntimeOnly("io.github.team-sneakymouse:sneakyitems:2026.12.24-7fcb61d5d871")
}

tasks.processResources {
	inputs.property("version", project.version.toString())
	filesMatching("paper-plugin.yml") {
		expand("version" to project.version.toString())
	}
}

tasks.jar {
	archiveBaseName.set(rootProject.name)
	archiveFileName.set("${rootProject.name}-${project.version}.jar")
	manifest {
		attributes["Main-Class"] = "com.danidipp.sneakynpcs.SneakyNPCs"
	}

	from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) })
	duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

tasks.test {
	useJUnitPlatform()
}

configure<JavaPluginExtension> {
	toolchain.languageVersion = JavaLanguageVersion.of(25)
	sourceSets {
		main {
			java.srcDir("src/main/kotlin")
			resources.srcDir(file("src/resources"))
		}
	}
}

publishing {
	publications {
		create<MavenPublication>("maven") {
			artifactId = rootProject.name
			artifact(tasks.jar) {
				classifier = null
			}
			pom {
				name.set("SneakyNPCs")
				description.set("Paper plugin for managing NPC GUIs.")
				url.set("https://github.com/Team-Sneakymouse/SneakyNPCs")
				properties.put("sneakyrp.deployment.type", "paper-plugin")
				scm {
					url.set("https://github.com/Team-Sneakymouse/SneakyNPCs")
					connection.set("scm:git:https://github.com/Team-Sneakymouse/SneakyNPCs.git")
				}
			}
		}
	}
	repositories {
		maven {
			name = "sneakyrp"
			url = uri("https://maven.sneakyrp.com/sneakymouse")
			credentials(PasswordCredentials::class)
			authentication {
				create<org.gradle.authentication.http.BasicAuthentication>("basic")
			}
		}
	}
}

tasks.withType<PublishToMavenRepository>().configureEach {
	dependsOn(tasks.check)
}
