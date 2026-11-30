# SEC-STO-4: remove verbose, debug and info logging from release builds.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Optional integrations referenced by Tink and the S3 client that the app doesn't use
# (Google Cloud KMS, Joda-Time, the AWS common runtime). If R8 reports other missing classes,
# check build/outputs/mapping/release/missing_rules.txt before adding them here.
-dontwarn com.google.api.client.**
-dontwarn org.joda.time.**
-dontwarn aws.sdk.kotlin.crt.**
-dontwarn aws.smithy.kotlin.runtime.crt.**
-dontwarn aws.crt.**
