name := "clipup"
// The version changes whenever a file in public/ changes. Browsers compare a tag made from the file's address, which
// includes this version; with a fixed version they were told "not modified" and kept showing the old page after updates.
version := {
  val files = (baseDirectory.value / "public" ** "*").get.filter(_.isFile).sortBy(_.getPath)
  val md = java.security.MessageDigest.getInstance("SHA-256")
  files.foreach(f => md.update(IO.readBytes(f)))
  "1.0-" + md.digest.take(6).map("%02x".format(_)).mkString
}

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
