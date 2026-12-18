emodel-archetype
================

A Maven archetype that generates a starter Cambium project. It has no Java API, so there is no Javadoc: this jar
exists because Maven Central requires a -javadoc.jar beside every published jar.

Generate a project with it:

  mvn archetype:generate -DarchetypeGroupId=com.humanfactor.emf -DarchetypeArtifactId=emodel-archetype -DarchetypeVersion=<version>

Documentation: https://sdybiec.github.io/Cambium/
