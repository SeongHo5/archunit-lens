# IDE scenarios

The IDE scenarios check what only a real IDE shows: the light fixtures of `./gradlew test` run in unit test mode, where
the platform takes other paths in places (#185 passed its unit test and failed in the IDE). Run them with the command
below. The task needs a display and its artifacts directory, and it is not part of `./gradlew check`.

```shell
mkdir -p build/reports/testIdeScenarios
./gradlew testIdeScenarios
```

`testIdeScenarios` is a second `TestIdePerformanceTask`, registered through `intellijPlatformTesting` in
`build.gradle.kts`, with a sandbox of its own and the unattended start of `testIdePerformance`
(`src/test/performance/README.md`). It runs the script `ide-scenarios.ijperf` in one IDE. All scenarios are in that
one script, because the unload must come last and the task runs several scripts in the order in which the file system
lists them, stopping at the first that fails. `prepareIdeScenarioTestData` copies the script to `build/ide-scenarios`,
fills in the classes directory of the `performanceSmoke` source set as for the smoke, and copies
`scenario-java-project` there as `scenario-project`, with the ArchUnit stubs of the unit tests
(`src/test/testData/archunitEntryPoints`), so the rule entry points resolve without an ArchUnit library; the project
has its own stubs of `@ArchTest` and `@AnalyzeClasses`. Its rule class carries `@AnalyzeClasses(packages =
"com.example")`, because ArchUnit Lens evaluates only rules that ArchUnit would run, and that scope contains every
class the scenarios check.

## Scenarios

`ide-scenarios.ijperf` runs them in this order:

1. Suffix rename. `SuffixRenameScenario.prepare` opens `service/Billing.java`, waits up to 180 s for the warning
   `Class name does not end with 'Service'`, and puts the caret on it. The script then runs `%altEnter Rename class to end
   with|true`, the command of the bundled performance testing plugin that invokes an intention the way the Alt+Enter
   popup does (`ShowIntentionActionsHandler.chooseActionAndInvoke`), so the platform starts the quick fix in a write
   action exactly when the fix asks for one. `SuffixRenameScenario.verify` waits until `service/Billing.java` is gone
   and `service/BillingService.java` declares `class BillingService`, `app/App.java` uses the new name, and a daemon
   pass that started after the rename leaves no warning of the `ArchUnitLens` inspection in the file. It reads files
   and documents, not Java PSI, because the class loader it runs with does not see the Java plugin.
2. Rule refresh. `RuleRefreshScenario.run` shows the `ArchUnit Lens` tool window, opens `handler/OrderHandler.java` and
   waits for a daemon pass without a warning, selects the rule `handlers_should_end_with_handler` in the Rule Overview,
   and changes its `haveSimpleNameEndingWith("Handler")` to `"Command"` in the document of the rule file, in a write
   command as a user edit. Without any refresh by the scenario, the details of the still selected rule must show
   `Command` and a daemon pass must put the warning `Class name does not end with 'Command'` on `OrderHandler`.

3. Plugin unload, after the scenarios above used the plugin and with the Rule Overview still shown.
   `PluginUnloadScenario.unload` first checks its class loader path matcher against six embedded reports (see
   [Plugin unload](#plugin-unload)) and fails when one gives the wrong answer. It asks the platform whether the plugin
   can be unloaded without restart (`DynamicPlugins.checkCanUnloadWithoutRestart`) and fails with the reason it gives.
   It then disables and unloads the plugin with `DynamicPlugins.unloadPlugin`, recording the errors logged meanwhile
   (see [Error check](#error-check)), and fails when one of them names the plugin or when the unload fails. Once the
   unload has returned and the EDT has run the events queued during it, it waits up to 30 s for the class loader of
   the plugin to be collected, with the collector that the platform uses for its own wait (`GCWatcher`). When the
   class loader stays, it logs the threads whose inherited access control context reaches it, writes a memory
   snapshot, and logs the paths of references to the class loader; it fails unless every path is the one allowed
   thread path. These lines in `idea.log` show the result:

   ```text
   ArchUnit Lens class loader path matcher: the thread path observed on CI: allowed=true, expected true
   ArchUnit Lens class loader path matcher: a path through Thread.contextClassLoader: allowed=false, expected false
   ArchUnit Lens class loader path matcher: a path through a java.lang.Class: allowed=false, expected false
   ArchUnit Lens class loader path matcher: an empty report: allowed=false, expected false
   ArchUnit Lens class loader path matcher: a thread path rooted in a plugin class: allowed=false, expected false
   ArchUnit Lens class loader path matcher: allowed path plus a contextClassLoader path: allowed=false, expected false
   ArchUnit Lens unload check: no reason against unloading without restart
   ArchUnit Lens unload result: unloaded=true
   ArchUnit Lens errors until the unload returned: plugin=0 other=0
   ArchUnit Lens class loader collection: collected=true after <n> ms
   ```

   See [Plugin unload](#plugin-unload) for why the scenario does not use the wait of the platform, and which path
   does not fail.

The script runs `PluginErrorCheck.check`, described below, before the unload and once more after it. Each wait has a
timeout and fails with the state it read last. The classes of the scenarios run in the IDE through `%runClassInPlugin`.
None of them references a plugin class, and all run with the class loader of the performance testing plugin
(`com.jetbrains.performancePlugin`) as the parent of the class loader that `%runClassInPlugin` creates for them. With
the plugin's class loader as that parent, the unload check failed in run
[49193132559](https://github.com/SeongHo5/archunit-lens/actions/runs/49193132559): an editor that a scenario opened kept
the scenario's class loader in its access control context, and with it the class loader of the plugin. The
`ArchUnitLens` inspection, the Rule Overview, and the quick fix text are found by their identifiers and English texts.
`IdeScenarioExpectationTest`, part of `./gradlew test`, highlights the files of `scenario-java-project` in a light
fixture and fails when a warning text that the scenario classes wait for, or the intention name of the script's
`%altEnter`, is not one that the plugin shows there. It reads both from the scenario classes and the script, so a
changed warning text fails the pull request instead of the scheduled run (#389).

## Error check

`PluginErrorCheck.check` reads the error pool of the IDE, which receives every error that the IDE logs, and fails
when an error names `io.github.archunitlens` in its message or stack trace. Its `idea.log` line counts both kinds, and
it lists each error with its first lines:

```text
ArchUnit Lens IDE scenario errors: plugin=0 other=0
```

Errors reach the pool asynchronously, through one queue in the order they are logged. The check logs a marker error
first and reads the pool after the marker arrived, so every error logged before the check is counted, and it fails
when the marker does not arrive, so an empty pool cannot pass by accident. The marker is the expected `ERROR` line of
`idea.log` (`ArchUnit Lens IDE scenario error check marker: this error is expected ...`), three times in a full run;
the performance testing plugin also copies it, like every error, to `errors/` next to `idea.log`.

The unload clears the pool: `DynamicPlugins.unloadPluginWithoutProgress` disposes the services, extensions, and tool
windows of the plugin and then calls `MessagePool.clearErrors`. An error that a `dispose()` of the plugin logs, or any
error logged between the check before the unload and the unload, is therefore gone when the check after the unload
reads the pool. The unload scenario reads those errors itself, with a listener of the pool (`MessagePoolListener`,
whose `beforeEntryAdded` receives each error before the pool adds it):

- It registers the listener just before `DynamicPlugins.unloadPlugin` and also takes what the pool holds at that
  moment, which is every error since the IDE started that reached the pool, including those after the check before
  the unload.
- After the unload has returned, it logs the marker and waits until the listener received it, so every error logged
  until then is recorded, and removes the listener.
- It applies the rule of the check to what it recorded and logs
  `ArchUnit Lens errors until the unload returned: plugin=<n> other=<n>`, with each error as the check lists them.
- It keeps the text of each error only, because an error created by plugin code holds the classes of its stack trace
  and with them the class loader whose collection the scenario checks next.

So the check before the unload covers the scenarios, the unload scenario everything up to the end of the unload, and
the check after the unload the errors that reached the pool after it was cleared, such as an error logged by a task
that the unload cancelled.

Limits:

- Errors that do not name the plugin are listed, not failed on: the platform and bundled plugins log errors of their
  own on the CI runner.
- An error whose stack trace passes through a scenario class counts as a plugin error, since the scenario classes are
  in `io.github.archunitlens.performance.scenarios`.
- An error logged after the check, while the IDE exits, is not counted; it is still in `idea.log`.
- The pool keeps 100 errors and drops later ones before any listener sees them. When it is full, the check and the
  unload scenario fail because they cannot tell whether every error reached them.

## Platform classes

The scenario classes are never packaged into the plugin (`verifyPluginJarExcludesTestOnlyCode`), and use these
internal classes of the IntelliJ Platform where no public API does the same:

- `com.intellij.ide.plugins.DynamicPlugins`, with `DynamicPlugins.UnloadPluginOptions`, and
  `com.intellij.ide.plugins.PluginMainDescriptor`: the unload check and the unload.
- `com.intellij.ide.plugins.cl.PluginAwareClassLoader`: the plugin of a class loader, to name the threads that keep
  the class loader of the plugin.
- `com.intellij.util.ref.GCWatcher` (`tryCollect` is marked `@TestOnly`; the platform calls it for its own wait after
  an unload): the wait for the class loader.
- `com.intellij.util.MemoryDumpHelper`, `com.intellij.diagnostic.hprof.analysis.HProfAnalysis`, and
  `com.intellij.diagnostic.hprof.analysis.AnalyzeClassloaderReferencesGraph`, not annotated but part of the platform's
  diagnostics: the memory snapshot and its analysis when the class loader stays.
- `com.intellij.diagnostic.MessagePool`, `com.intellij.diagnostic.MessagePoolListener`, and
  `com.intellij.diagnostic.AbstractMessage`: the error pool of the error check and the errors recorded during the
  unload.

They are tied to the IDE release that the task runs, the one of the `intellijIdea(...)` target in `build.gradle.kts`,
so `testIdeScenarios` refuses `-PplatformVersion` and `Scheduled Checks` runs it on the compile target only. The
highlights are read from the markup model of the document (`DocumentMarkupModel.forDocument` and
`HighlightInfo.fromRangeHighlighter`) and the daemon passes counted through `DaemonCodeAnalyzer.DAEMON_EVENT_TOPIC`,
because the readers of `DaemonCodeAnalyzerImpl` are test-only.

`./gradlew check` compiles the `performanceSmoke` source set, so a change of an internal declaration that these
classes use fails the pull request that makes it; the scenarios themselves run only in `Scheduled Checks`.

## Plugin unload

Two checks cover dynamic loading and unloading:

- `verifyPlugin` fails with the `NOT_DYNAMIC` level of `docs/compatibility-policy.md` when Plugin Verifier says
  `Plugin probably cannot be enabled or disabled without IDE restart`. Plugin Verifier prints that verdict only to its
  console output (`Dynamic Plugin Eligibility:`), not to its report files.
- The unload scenario above checks the running IDE: the reasons of the platform, the unload, and the collection of
  the class loader.

The scenario does not use the wait of the platform (`UnloadPluginOptions.waitForClassloaderUnload`). That wait runs on
the EDT inside the modal unload (`DynamicPlugins.unloadPlugin` always runs it in a modal context), where nothing queued
for the EDT can run, so it cannot tell a class loader that plugin code holds from one that the platform has not
released yet. In run [49032046732](https://github.com/SeongHo5/archunit-lens/actions/runs/49032046732) of
`Scheduled Checks`, on IntelliJ IDEA 2025.3.6.3, the class loader was not collected within that wait of 30 s, held by
a continuation of the tool window waiting for the EDT; no class of the plugin is on the path:

```text
Snapshot analysis result: Root 1:
  ROOT: Global JNI
  (root): com.intellij.util.lang.PathClassLoader
  classes: java.util.ArrayList
  elementData: java.lang.Object[]
  []: java.lang.Class
  reflectionData: com.intellij.openapi.application.impl.NonBlockingFlushQueue
  skippedWriteIntentQueue: com.intellij.openapi.util.Ref
  myValue: it.unimi.dsi.fastutil.objects.ObjectArrayList
  a: java.lang.Object[]
  []: com.intellij.openapi.application.impl.NonBlockingFlushQueue$RunnableInfo
  runnable: com.intellij.openapi.application.TransactionGuardImpl$2
  val$runnable: com.intellij.openapi.application.impl.DispatchedRunnable
  _completionHandle: kotlinx.coroutines.InvokeOnCancelling
  job: kotlinx.coroutines.DispatchedCoroutine
  uCont: com.intellij.openapi.wm.impl.ToolWindowImpl$1$1
  this$0: com.intellij.openapi.wm.impl.ToolWindowImpl
  stripeTitleProvider: com.intellij.toolWindow.ToolwindowKt$$Lambda
* arg$1: com.intellij.ide.plugins.cl.PluginClassLoader
```

The stripe title supplier of the platform captures the class loader of every plugin whose tool window takes its title
from the plugin's resource bundle. The IntelliJ Platform SDK documentation (Dynamic Plugins, Troubleshooting) says that
the IDE waits for the class loader in the same way when a plugin is uninstalled or updated, and asks for a restart when
it is not collected. So on this platform version an update or uninstall of the plugin may ask for a restart; this was
seen with the unload API of the platform in the scenario IDE, not verified in the Plugins settings.

After the modal unload has returned, with the same plugin code on IntelliJ IDEA 2025.3.6.3, the class loader was
collected after 4594 ms in run [49191259448](https://github.com/SeongHo5/archunit-lens/actions/runs/49191259448) and
after 4921 ms in run [49195868125](https://github.com/SeongHo5/archunit-lens/actions/runs/49195868125). In runs
[49195824606](https://github.com/SeongHo5/archunit-lens/actions/runs/49195824606) and
[49198003185](https://github.com/SeongHo5/archunit-lens/actions/runs/49198003185) it was not collected within 30 s,
kept by a thread whose inherited access control context holds a protection domain of the plugin:

```text
Root 1:
  ROOT: Thread object
  (root): java.lang.Thread
  inheritedAccessControlContext: java.security.AccessControlContext
  context: java.security.ProtectionDomain[]
  []: java.security.ProtectionDomain
* classloader: com.intellij.ide.plugins.cl.PluginClassLoader
```

A thread copies the access control context of the code that starts it, so a thread that the platform starts while
plugin code is on the stack keeps the class loader of the plugin until the thread ends; a pool of the platform that
starts a worker when plugin code submits a task does that. The plugin starts no thread and owns no executor: a search
of `src/main` for `Thread`, `thread {`, `Executors`, `ExecutorService`, `ForkJoin`, `CoroutineScope`, `launch`,
`executeOnPooledThread`, and `Task.Backgroundable` finds only the `Task.Backgroundable` of "Find violations of this
rule" in the Rule Overview, which the platform runs on a thread of its own pool. The plugin hands work to the platform
only through that task and through `ReadAction.nonBlocking(...)` in the Rule Overview, submitted with
`submit(AppExecutorUtil.getAppExecutorService())` or run inside that task with `executeSynchronously()`; the two
`javax.swing.Timer`s of the Rule Overview run on the EDT. So an update or uninstall of the plugin may now and then ask for a restart on
this platform version.

The scenario therefore allows exactly the path above, the lines from `ROOT: Thread object` to
`* classloader: com.intellij.ide.plugins.cl.PluginClassLoader` with the same fields and types, and fails on a report
with any other path, or with no path. Allowing a path rather than forbidding the name of the plugin matters because
the report prints runtime classes: a platform cache that holds a class of the plugin shows `java.lang.Class`, and
`Thread.contextClassLoader` shows only the thread, so neither names `io.github.archunitlens`.
`isAllowedClassLoaderReport` in `ClassLoaderPaths.kt` is a pure function of the report text, and every run checks it
first against six embedded reports. The path above must be allowed. These must not: a path through
`contextClassLoader`, one through a `java.lang.Class`, an empty report, the path above with a thread class of
`io.github.archunitlens` as its root, and a report with two roots of which only one is the path above. The last
three tell the strict matcher from a looser one that looks for `inheritedAccessControlContext` or for the name of
the plugin.

The allowed path cannot tell a thread of the platform from a thread that the plugin would start: both are a
`java.lang.Thread` whose inherited context holds a protection domain of the plugin. The search above, repeated when
the plugin's use of threads changes, is what rules out the second. The line
`ArchUnit Lens threads that inherited the class loader:` names the threads whose inherited context holds a protection
domain of the plugin; `testIdeScenarios` opens `java.security` to read it
(`--add-opens=java.base/java.security=ALL-UNNAMED`). The path was observed on IntelliJ IDEA 2025.3.6.3; when the
`intellijIdea(...)` target changes, confirm it again in the `idea.log` of a run before relying on it, and change
`ALLOWED_PATH` and the README together.

To read a logged path, start at the root and follow the fields to the line marked `*`, the class loader. When the
class loader stays after the scenario's wait, the scenario writes a memory snapshot and logs the paths of strong
references to the class loader, analyzed as the platform analyzes them, in a `WARN` line of `idea.log` that starts
with `ArchUnit Lens class loader references in`; when they are all the allowed path, the line
`ArchUnit Lens class loader kept only by the allowed thread path; not a failure` follows. The snapshot is
`build/reports/testIdeScenarios/ide-scenarios/unload-io.github.archunitlens-<date>.hprof`. The `ide-scenarios`
artifact of `Scheduled Checks` leaves it out, because a heap dump of the IDE is large; to get it, run
`./gradlew testIdeScenarios` locally, or follow the procedure of the IntelliJ Platform SDK documentation
(Dynamic Plugins, Diagnosing Leaks) in an IDE that `./gradlew runIde` starts:

1. Add `-XX:+UnlockDiagnosticVMOptions` to the JVM arguments of `runIde` (`testIdeScenarios` sets it).
2. Set the registry key `ide.plugins.snapshot.on.unload.fail` to `true`.
3. Use the plugin, then disable it in **Settings | Plugins**.
4. Open the `.hprof` file written to the user home directory, find the `PluginClassLoader` of `io.github.archunitlens`,
   and follow the references to it.

## Where it runs

The `ide-scenarios` job of the `Scheduled Checks` workflow (`.github/workflows/scheduled-checks.yml`) runs the task
every Monday and on demand, on the compile target and the virtual display `:99`, with the 12 minute limit and the
diagnostics of `.github/scripts/run-performance-smoke.sh`. It keeps `build/reports/testIdeScenarios`, with the
`idea.log` and `errors/` of the script in `ide-scenarios/`, as the `ide-scenarios` artifact for 90 days,
without the `.hprof` files, whether the run passed or not. A failed job is reported like the other jobs of the
workflow.
