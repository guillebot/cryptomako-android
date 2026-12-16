plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "net.gschimmel.cryptomako.vault"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            // Keep CryptorProvider ServiceLoader entries
            pickFirsts += "META-INF/services/org.cryptomator.cryptolib.api.CryptorProvider"
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/*.kotlin_module",
            )
        }
    }
}

configurations.configureEach {
    resolutionStrategy.force(
        "com.google.guava:guava:33.8.0-android",
        "org.cryptomator:siv-mode:2.0.0-rc1",
    )
}

dependencies {
    api("org.cryptomator:cryptolib:2.4.0")
    // Strict pin: cryptolib resolves guava-jre unless forced; Android needs -android (CVE-2026-102554).
    implementation("com.google.guava:guava:33.8.0-android") {
        because("CVE-2026-102554; prevent cryptolib from pulling guava-jre")
    }
    // cryptolib 2.4.0 still depends on siv-mode 1.6.1 (shaded BC 1.80); 2.0.0-rc1 has no shaded BC.
    implementation("org.cryptomator:siv-mode:2.0.0-rc1") {
        because("siv-mode 1.6.1 embeds vulnerable Bouncy Castle 1.80")
    }
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("org.slf4j:slf4j-nop:2.0.17")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.1.10")
}
