name := "clipup"
version := "1.0"

lazy val root = (project in file(".")).enablePlugins(PlayJava)

scalaVersion := "2.13.17"
// Play may pull in a slightly newer Scala library; allow that instead of failing the build.
allowUnsafeScalaLibUpgrade := true

libraryDependencies += guice

javacOptions ++= Seq("-encoding", "UTF-8", "-Xlint:unchecked")
