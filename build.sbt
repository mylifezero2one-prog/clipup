name := "clipup"
version := "1.0"

lazy val root = (project in file(".")).enablePlugins(PlayJava)

scalaVersion := "2.13.17"
// Play may pull in a slightly newer Scala library; allow that instead of failing the build.
allowUnsafeScalaLibUpgrade := true

libraryDependencies ++= Seq(
  guice,
  // Databases: H2 runs inside the app; PostgreSQL is used when DATABASE_URL is set
  "com.h2database" % "h2" % "2.3.232",
  "org.postgresql" % "postgresql" % "42.7.4",
  // Checks "Continue with Google" sign-ins
  "com.google.api-client" % "google-api-client" % "2.7.0",
  // Phone and computer pop-up notifications (Web Push), from github.com/web-push-libs/webpush-java
  "nl.martijndwars" % "web-push" % "5.1.2",
  "org.bouncycastle" % "bcprov-jdk18on" % "1.79"
)

javacOptions ++= Seq("-encoding", "UTF-8", "-Xlint:unchecked")
