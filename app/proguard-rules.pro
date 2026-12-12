# R8 rules for the release build.
# No reflection-based serialization (org.json + HttpURLConnection), so the consumer rules shipped
# with AndroidX are sufficient. Services and activities are kept through the manifest.
