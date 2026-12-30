import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.cloudnx.lectorpdf"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "com.cloudnx.lectorpdf"
        minSdk = 26
        targetSdk = 37
        versionCode = 15
        versionName = "1.3.11"
        resValue("string", "app_name", "Lector NX")
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        create("qa") {
            initWith(getByName("release"))
            applicationIdSuffix = ".pruebas"
            versionNameSuffix = "-pruebas"
            resValue("string", "app_name", "Lector NX Pruebas")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    buildFeatures {
        buildConfig = true
        resValues = true
        compose = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.all { test ->
            test.dependsOn(tasks.named("extractPdfBoxTestResources"))
            test.classpath += files(layout.buildDirectory.dir("generated/pdfbox-test-resources"))
        }
    }
    packaging.resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
}
androidComponents {
    onVariants(selector().withBuildType("qa")) { variant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set("app-qa-unsigned.apk")
        }
    }
}
kotlin.compilerOptions.jvmTarget = JvmTarget.JVM_17
ksp { arg("room.schemaLocation", "$projectDir/schemas") }

val pdfboxTestAssets = configurations.create("pdfboxTestAssets") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

val extractPdfBoxTestResources = tasks.register<Sync>("extractPdfBoxTestResources") {
    from(pdfboxTestAssets.elements.map { locations -> locations.map { zipTree(it.asFile) } }) {
        include("assets/com/tom_roush/**")
        eachFile { path = path.removePrefix("assets/") }
        includeEmptyDirs = false
    }
    into(layout.buildDirectory.dir("generated/pdfbox-test-resources"))
}

dependencies {
    implementation(libs.material)
    implementation(libs.icons)
    implementation(libs.activity)
    implementation(libs.lifecycle)
    implementation(libs.lifecycle.runtime)
    implementation(libs.core)
    implementation(libs.room)
    ksp(libs.room.compiler)
    implementation(libs.datastore)
    implementation(libs.pdfbox)
    implementation(libs.ocr)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    pdfboxTestAssets(libs.pdfbox)
}
