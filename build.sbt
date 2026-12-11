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
  "org.postgresql" % "postgresql" % "42.7.4"
)

javacOptions ++= Seq("-encoding", "UTF-8", "-Xlint:unchecked")
