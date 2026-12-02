String log = new File(basedir, "build.log").text

// the missing SNAPSHOT is skipped with a warning
assert log.contains("[WARNING] Skipped cicd/ghost 1.0.0-feature-SNAPSHOT - the SNAPSHOT could not be pulled")
assert log.contains("BUILD SUCCESS")
assert !new File(basedir, ".claude/skills/ghost").exists()

// the skipped skill is not locked
File lock = new File(basedir, "skills.lock.yaml")
assert !lock.exists() || !lock.text.contains("cicd/ghost")
