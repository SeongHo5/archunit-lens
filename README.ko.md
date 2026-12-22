# ArchUnit Lens

[![CI](https://github.com/SeongHo5/archunit-lens/actions/workflows/ci.yml/badge.svg)](https://github.com/SeongHo5/archunit-lens/actions/workflows/ci.yml)
[![Plugin Verification](https://github.com/SeongHo5/archunit-lens/actions/workflows/plugin-verification.yml/badge.svg)](https://github.com/SeongHo5/archunit-lens/actions/workflows/plugin-verification.yml)

[English](README.md)

**ArchUnit 규칙 위반을 코딩 중 IDE에서 먼저 확인합니다.** ArchUnit Lens는 보수적으로 정적 해석 가능한 Java ArchUnit rule subset을 IntelliJ IDEA live inspection으로 보여주는 플러그인입니다. 빠른 피드백을 제공하지만 최종 기준은 계속 ArchUnit 테스트입니다.

## 설치

JetBrains Marketplace에서 플러그인을 설치합니다.

[플러그인 설치](https://plugins.jetbrains.com/plugin/32603)

또는 IDE에서 직접 설치합니다.

1. **Settings / Preferences**를 엽니다.
2. **Plugins**로 이동합니다.
3. **Marketplace** 탭을 엽니다.
4. **ArchUnit Lens**를 검색합니다.
5. **Install**을 클릭합니다.

[GitHub Releases](https://github.com/SeongHo5/archunit-lens/releases)에서 받은 플러그인 ZIP이 이 저장소의 릴리스 워크플로에서 빌드되었는지는 `gh attestation verify archunit-lens-VERSION-signed.zip -R SeongHo5/archunit-lens`로 확인합니다. 이 ZIP은 0.3.3 이후 릴리스부터 첨부됩니다. JetBrains Marketplace에서 받은 ZIP에는 Marketplace 서명이 추가되어 있어 이 방법으로 검증되지 않습니다.

## 처음 5분 흐름

1. IntelliJ IDEA에서 플러그인을 설치하거나 `runIde`로 실행합니다.
2. `@ArchTest static final ArchRule` field가 있는 Java 프로젝트를 엽니다.
3. rule의 `@AnalyzeClasses(packages = ...)` scope 안에 있는 Java 파일을 수정합니다.
4. 에디터 warning과 안전한 quick fix를 확인합니다.
5. 오른쪽 tool window bar의 **ArchUnit Lens**에서 발견된 rule을 확인합니다.

```java
@ArchTest
static final ArchRule mapperAnnotationMustBeExclusive =
    classes()
        .that()
        .areAnnotatedWith("org.mapstruct.Mapper")
        .should()
        .notBeAnnotatedWith("com.example.SecondaryMapper")
        .because("Mapper annotations must be exclusive.");
```

## 0.5.0 지원 범위

ArchUnit Lens는 정적으로 증명 가능한 Java rule field 패턴만 live warning으로 표시합니다. 지원하지 않거나 의미가 불확실한 DSL chain은 가능한 경우 Rule Overview metadata로만 보존하며 live warning을 만들지 않습니다. canonical 지원 범위는 [`docs/rule-support-matrix.md`](docs/rule-support-matrix.md)입니다. ArchUnit과 판정이 다른 것으로 알려진 경우는 [Known differences from ArchUnit](docs/rule-support-matrix.md#known-differences-from-archunit)에 정리되어 있습니다. rule을 평가하는 방식과 warning이 있거나 없는 것의 의미는 [How ArchUnit Lens evaluates rules](docs/evaluation-model.md)(영문)에서 설명합니다.

Live rule은 진입점 static method의 선언 소유자가 `com.tngtech.archunit.lang.syntax.ArchRuleDefinition`으로 유일하게 resolve될 때만 활성화됩니다. qualified call과 명시적·wildcard static import는 소유권이 확인되는 경우 지원합니다. `priority(Priority.HIGH).classes()`처럼 진입점 앞에 `priority(...)`를 붙인 rule은 붙이지 않은 rule과 같은 판정을 받습니다. 이름이 같은 프로젝트 helper(`priority(...)` helper 포함), 미해결 또는 모호한 root, field에 담아 둔 `Creator`는 metadata-only로 유지하며 helper body를 해석하지 않습니다. `layeredArchitecture()`와 `onionArchitecture()` rule의 진입점은 같은 방식으로 `com.tngtech.archunit.library.Architectures`로 resolve되어야 합니다.

최초 live warning subset은 다음입니다.

- dependency rule: 지원되는 class selector가 있거나 없는 `noClasses()`와, 지원되는 class predicate 하나가 뒤따르는 `dependOnClassesThat()`입니다. 예를 들어 `resideInAPackage(...)`, `haveSimpleNameEndingWith(...)`, `areAnnotatedWith(...)`를 target으로 쓸 수 있습니다. selector는 dependency를 가진 class에, target은 dependency가 가리키는 class에 평가합니다. JDK나 library의 target은 ArchUnit처럼 class 파일을 읽어 판정하지만, Kotlin class는 library에 있는 것도 이름과 package만 판정합니다. ArchUnit이 class 파일에서 dependency를 읽는 위치에서 경고합니다: supertype, field·method·constructor signature, class 파일에 남는 annotation, javac가 기록한 owner의 access, `instanceof` 검사, class literal, 그리고 module의 ArchUnit이 1.5.0 이상이면 `catch` 절의 타입
- access rule: dependency rule의 `dependOnClassesThat()` 자리에 `accessClassesThat()`을 쓴 rule입니다. access만 셉니다: javac가 기록한 owner에 대한 field access, method·constructor 호출, method·constructor reference이며, ArchUnit처럼 class가 자기 member에 하는 access도 포함합니다. field type이나 supertype처럼 이름만 쓴 타입은 access가 아닙니다. 소스에 코드가 없어도 암묵적 `super()`의 superclass 생성자 호출, 선언에서 초기화한 field에 쓰는 코드, enum이 자기 상수에 하는 access, record가 자기 component에 하는 access도 셉니다
- 일부 class만 허용하는 rule: 지원되는 class selector가 있거나 없는 `classes()`와, 지원되는 class predicate 하나가 뒤따르는 `onlyDependOnClassesThat()` 또는 `onlyAccessClassesThat()`입니다. 예를 들어 `classes().that().resideInAPackage("..domain..").should().onlyDependOnClassesThat().resideInAnyPackage("..domain..", "java..")`를 쓸 수 있습니다. predicate가 선택하지 않는 target에 대한 dependency나 access마다 경고합니다. primitive type과 class가 자신을 참조하는 것은 dependency가 아니지만, class가 자기 member에 하는 access는 셉니다. superclass `java.lang.Object`처럼 소스에 적지 않아도 class가 갖는 JDK 타입은 rule이 허용하지 않아도 보고하지 않습니다. `dependOnClassesThat()`을 쓴 `classes()`와 `onlyDependOnClassesThat()`을 쓴 `noClasses()`는 metadata-only로 남습니다. dependency rule, access rule, 일부 class만 허용하는 rule과 아래의 layer rule, exact access rule은 ArchUnit 1.0.1 이상이거나 버전을 알 수 없을 때 평가합니다. 그보다 오래된 ArchUnit은 읽는 dependency와 access가 다르므로 rule을 평가하지 않는 것으로 표시합니다
- layer rule: 고려할 dependency를 고르는 세 가지 방법 중 하나를 쓴 `layeredArchitecture()`와, package identifier로 정의한 layer, 그리고 `mayNotBeAccessedByAnyLayer()`, `mayOnlyBeAccessedByLayers(...)`, `mayNotAccessAnyLayer()`, `mayOnlyAccessLayers(...)` 제약입니다. 제약을 어기는 dependency마다 그 dependency를 가진 class의 파일에 warning 하나를 표시하고, 두 class의 layer와 어긴 제약을 모두 알려 줍니다. `optionalLayer(...)`, `withOptionalLayers(...)`, class나 class 이름을 받는 `ignoreDependency(...)`도 읽습니다. ArchUnit에서 rule을 실패시키는 빈 layer는 경고하지 않으며, test가 import하지 않지만 import된 class가 참조하면 ArchUnit이 보고하는 class도 경고하지 않습니다. predicate로 정의한 layer나 `ensureAllClassesAreContainedInArchitecture()`를 쓴 rule은 metadata-only로 남습니다
- onion rule: `domainModels(...)`, `domainServices(...)`, `applicationServices(...)`, `adapter(name, ...)`를 package identifier로 정의한 `onionArchitecture()`입니다. ArchUnit이 이 선언으로 만드는 layer rule 그대로 읽습니다. 각 부분에는 그 바깥쪽 부분만 access할 수 있고, adapter에는 다른 adapter가 access할 수 없으며, 어느 부분에도 속하지 않는 class는 어떤 부분에도 access할 수 없습니다. warning은 `domain model`, `rest adapter`처럼 ArchUnit이 쓰는 layer 이름으로 알려 줍니다. 위 layer rule이 읽는 것과 읽지 않는 것은 onion rule에도 똑같이 적용됩니다. layer rule과 onion rule의 field는 `ArchRule`로 선언하세요. `LayeredArchitecture`나 `OnionArchitecture`로 선언하면 다른 코드가 그 field로 rule을 바꿀 수 있어서, `private`이고, 같은 파일의 다른 코드가 쓰지 않으며, Lombok의 `@Getter`처럼 코드를 생성할 수 있는 annotation이 없을 때만 평가합니다
- class suffix rule
- `classes()` rule이 받는 class condition을 쓴 `noClasses()` rule. 지원되는 class selector는 무엇이든 쓸 수 있고, selector가 없어도 됩니다. 예: `noClasses().that().areAnnotatedWith("com.example.A").should().beAnnotatedWith("com.example.B")`, `noClasses().that().resideInAPackage("..api..").should().haveSimpleNameEndingWith("Impl")`. condition을 만족하는 class에 warning을 표시합니다
- class 하나에 대한 rule: `classes()` rule의 condition을 받는 `theClass(...)`와 `noClasses()` rule의 condition을 받는 `noClass(...)`. class는 class literal이나 binary name으로 지정합니다. 예: `theClass(Order.class).should().bePublic()`
- annotation exclusivity rule
- positive/negative annotation, literal meta-annotation, single/any package(동일 클래스의 안전한 `private static final` literal `String[]` 포함), suffix/not-suffix, interface/non-interface, enum/non-enum, record/non-record, `JavaModifier.FINAL` 조건으로 구성한 static class convention
- 접근 수준(`arePublic()` ... `arePrivate()`, `bePublic()` ... `bePrivate()`, package-private 포함)과 ArchUnit이 클래스에서 읽는 modifier(`haveModifier`, `doNotHaveModifier`, `notHaveModifier`에 `PUBLIC`, `PROTECTED`, `PRIVATE`, `STATIC`, `FINAL`, `ABSTRACT`, `SYNTHETIC`)에 대한 class selector와 condition. member interface, enum, record가 static인 것처럼 javac가 암묵적으로 기록하는 modifier도 반영합니다
- 단순 이름(`haveSimpleName`, `haveSimpleNameStartingWith`, `haveSimpleNameContaining`)과 fully qualified name(`haveFullyQualifiedName`, `haveNameMatching`)에 대한 class selector와 condition, 그리고 각각의 부정형. 이름은 ArchUnit이 클래스 파일에서 읽는 값을 따릅니다. 익명 클래스의 단순 이름은 빈 문자열이고, fully qualified name은 `com.example.Outer$Nested` 같은 binary name입니다. 소스만으로는 이름을 확정할 수 없으므로 이름에 `$`가 들어간 top-level 클래스에는 단순 이름 warning을 표시하지 않습니다. local 클래스와 익명 클래스, 그리고 그 안에 선언된 클래스의 fully qualified name에는 javac가 붙이는 번호가 들어가므로, 번호와 관계없이 판정이 같을 때만 warning을 표시합니다
- 선언 위치에 대한 class selector와 condition: top-level, nested, member, inner, 익명, local 클래스(`areTopLevelClasses()` ... `areLocalClasses()`, `beTopLevelClasses()` ... `beLocalClasses()`와 각각의 부정형). inner 클래스는 ArchUnit의 정의대로 javac가 static으로 표시하지 않은 중첩 클래스입니다
- 타입 종류와 상속에 대한 class selector와 condition: `areAnnotations()`, `areAssignableTo`, `areAssignableFrom`, `implement`, `beAssignableTo`, `beAssignableFrom`과 각각의 부정형. 타입 인자는 resolve되는 class literal이나 String이어야 합니다. X가 라이브러리 코드이거나 `@AnalyzeClasses` package 밖에 있으면 ArchUnit이 X를 하위 클래스로 보지 못하므로 `areAssignableFrom(X)`는 상위 타입에 warning을 표시하지 않습니다
- 모든 leaf가 정적으로 지원될 때 `and()` / `or()`로 결합한 class predicate와 `andShould()` / `orShould()`로 결합한 class condition. ArchUnit처럼 왼쪽부터 결합하며 positive rule과 negative rule 모두에서 평가합니다. 예: `classes().that().resideInAPackage("..svc..").should().beInterfaces().orShould().beEnums()`. `orShould()`의 어느 쪽도 만족하지 않는 class에는 모든 대안을 알려 주는 warning 하나를 표시합니다
- `beAssignableTo(...)` 대상이 resolve되는 QueryMapper 형태 interface rule
- 클래스 파일에 남는 direct annotation과 전이적으로 합성된 annotation을 포함한 literal class/method meta-annotation rule(CLASS/RUNTIME 또는 기본 CLASS retention, SOURCE 경로 제외). 지원되는 selector를 모두 쓸 수 있습니다
- annotation 검사는 ArchUnit과 같이 클래스 파일에 남는 선언 annotation만 일치로 봅니다. SOURCE retention annotation은 일치하지 않고, 반복해서 쓴 `@Repeatable` annotation은 container로만 일치하며, field, method, constructor에 붙은 type-use 전용 annotation은 일치하지 않습니다.
- exact `noClasses()` field, signature-aware method, constructor access. `noClasses().that().resideInAPackage("..domain..").should().callMethod(...)`처럼 `that()` 뒤에 지원되는 class selector가 있어도 되고 없어도 됩니다. selector는 ArchUnit과 같이 접근이 들어 있는 코드를 가진 class에 대해 평가합니다. nested, local, 익명 class는 각각 별도의 class이므로, 애너테이션이 붙은 class 안의 익명 class에서 일어난 접근은 `areAnnotatedWith(...)` selector에 맞지 않습니다. 지원하지 않는 leaf가 섞인 selector는 rule 전체를 metadata-only로 둡니다. 컴파일 시 인라인되는 상수 필드 읽기는 제외하며, enum 상수를 포함한 비상수 읽기와 명시적인 쓰기는 계속 검출합니다. method/constructor signature는 primitive, array, erasure된 vararg type을 포함한 순서 있는 literal parameter class FQN으로 비교합니다. 소스의 non-static member constructor는 enclosing-instance type을 첫 parameter로 포함하며, 증명할 수 없는 compiled inner signature는 경고하지 않습니다. 모든 sibling이 지원될 때만 left-associative `andShould()` / `orShould()`를 live 평가합니다.
- ArchUnit의 모든 member subject에 대한 rule: `members()`, `fields()`, `codeUnits()`, `methods()`, `constructors()`와 각각의 `no...()`. ArchUnit이 그 subject에 선언한 지원 member condition(접근 수준, field와 method의 `beStatic()`/`beFinal()`, annotation과 meta-annotation, 이름, code unit의 `haveRawReturnType`)을 모두 쓸 수 있고, `andShould()`와 `orShould()`로 왼쪽부터 결합합니다. 예: `methods().that().areDeclaredInClassesThat().resideInAPackage("..api..").should().bePublic()`, `fields().that().areDeclaredInClassesThat().resideInAPackage("..domain..").should().bePrivate()`
- 이 rule들의 `that()` 뒤 member selector(생성자 포함): 접근 수준(`arePublic()` ... `arePrivate()`, package-private 포함), field와 method의 `areStatic()`/`areFinal()`, 이름(`haveName`, `haveNameMatching`, `haveNameStartingWith`, `haveNameContaining`, `haveNameEndingWith`), `haveRawReturnType`, class literal로 쓴 `haveRawParameterTypes`, field의 `haveRawType`, `areDeclaredIn`, `areAnnotatedWith`, `areMetaAnnotatedWith`와 그 부정형. `areDeclaredInClassesThat()` predicate를 몇 번이든 함께 쓸 수 있고, `noMethods().that().areStatic().and().haveNameMatching("set.*").should().bePublic()`처럼 `and()` / `or()`로 왼쪽부터 결합합니다. 생성자의 이름은 ArchUnit과 같이 `<init>`입니다. 타입 인자는 class로 해석되어야 하므로 `void.class` 같은 primitive type은 rule을 metadata-only로 둡니다. inner class, local/익명 class, enum의 생성자에 javac가 추가하는 파라미터는 소스에 없으므로 이런 생성자에서는 `haveRawParameterTypes`를 판정하지 않고 warning도 표시하지 않습니다
- ArchUnit과 같이 javac가 언어 명세에 따라 생성하는 멤버와 클래스도 평가합니다: 암묵적 기본 생성자(로컬 클래스 포함), enum의 `values()`/`valueOf(String)`와 private 생성자, record의 canonical 생성자, accessor, component field, `equals`/`hashCode`/`toString`, 익명 클래스(단순 이름이 빈 문자열)와 그 생성자, 애너테이션이 붙은 패키지의 `package-info`와 그 애너테이션. `codeUnits()` rule은 `static { ... }` 블록이 있는 클래스의 static initializer도 평가합니다. warning은 record header 또는 component, 타입 이름, 익명 클래스의 기반 타입, `static` 키워드, `package` 선언의 패키지 이름에 표시하고 대상을 함께 알려 줍니다. `$values()`, `$VALUES`, `this$0`, lambda 메서드처럼 컴파일러가 합성하는 멤버는 평가하지 않습니다
- literal/Java 상수 `packages`와 해석 가능한 `packagesOf` class literal의 `@AnalyzeClasses` package scope, 두 배열이 비어 있으면 test class의 package
- ArchUnit JUnit 5 engine이 rule을 실행하는 방식에 따른 실행 범위: 직접 붙이거나 runtime에 유지되는 meta-annotation으로 붙인 `@AnalyzeClasses`, test class가 superclass와 interface에서 상속하거나 `@ArchTest ArchTests` field로 포함하는 rule. 여러 test class가 실행하는 rule은 그 범위의 합집합에 적용되며, Rule Overview에 rule을 실행하는 test class가 모두 표시됩니다(`실행`). test class는 자기 module의 test runtime classpath에 있는 class만 가져오므로, rule은 그 module과 그 module이 의존하는 module의 파일에서만 경고합니다
- 순서와 개수에 관계없이 rule 끝에 붙은 `.because(...)`, `.as(...)`, `.allowEmptyShould(...)` 호출. 이 호출은 warning 대상을 바꾸지 않습니다. `because` reason은 literal이나 컴파일 타임 상수 식이면 표시하고, 상수가 아니면 reason 없이 live rule로 유지합니다. ArchUnit의 최종 rule 설명과 같이 `.as(...)`는 설명 전체를 바꾸므로 마지막 `.as(...)` 뒤의 `because`만 reason으로 표시합니다. modifier 뒤에 다른 호출이 이어지면 rule 전체를 metadata로만 보존합니다.
- package identifier, 이름, suffix, 정규식, 타입 이름, exact access의 member 이름처럼 지원하는 DSL 메서드의 String 인자를 string literal이나 컴파일 타임 상수 식으로 쓴 경우. rule 클래스나 다른 클래스, 라이브러리의 `static final String` 상수와 상수끼리의 연결식이 여기에 해당합니다. 메서드 호출, `final`이 아닌 field, initializer가 상수가 아닌 `final` field는 그 인자를 밝힌 reason과 함께 rule을 metadata-only로 유지합니다. 다른 파일의 상수를 고쳐도 rule을 다시 평가하며, `.as(...)`의 설명은 literal에서만 읽습니다
- `@ArchTest` field에 대입한 ArchUnit `GeneralCodingRules`의 사전 정의 rule `NO_CLASSES_SHOULD_USE_FIELD_INJECTION`, `NO_CLASSES_SHOULD_USE_JODATIME`, `OLD_DATE_AND_TIME_CLASSES_SHOULD_NOT_BE_USED`. 뒤에 `because(...)`, `as(...)`, `allowEmptyShould(...)`가 붙어도 됩니다. resolve된 class의 qualified name으로 알아봅니다. 첫 번째 rule은 ArchUnit 정의의 injection annotation(Spring `@Autowired`·`@Value`, Guice·`javax`·`jakarta` `@Inject`, `javax`·`jakarta` `@Resource`) 중 하나가 붙은 field를 보고하고, 생성자 주입과 setter 주입은 보고하지 않습니다. 나머지 두 rule은 각각 `org.joda.time` package(하위 package 제외)의 class에 대한 dependency와 `java.util.Date`, `java.util.Calendar`, `java.sql.Date`, `java.sql.Time`, `java.sql.Timestamp`에 대한 dependency를 보고합니다. 정의는 ArchUnit 1.4.1을 따르며, 차례로 ArchUnit 1.3.0, 1.0.1, 1.4.0부터 1.5.1까지 평가합니다. 다른 release의 ArchUnit JAR에서는 평가하지 않는 rule로 표시합니다. `NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS` 같은 나머지 사전 정의 rule은 ArchUnit Lens가 표현하지 못하는 부분을 reason으로 붙여 Rule Overview에 표시합니다. 상수별 내용은 [Predefined rules](docs/rule-support-matrix.md#predefined-rules)에 있습니다
- rule field나 method에 직접 또는 meta-annotation으로 붙은 실제 ArchUnit `@ArchIgnore`는 해당 rule을 live warning과 Rule Overview에서 제외합니다. rule을 실행하는 test class, `ArchTests` 포함 field, 포함된 class에 붙으면 그 경로로 실행되는 경우만 건너뜁니다. test class나 포함된 class가 구현한 interface에 `@ArchIgnore`가 있거나, superclass에 `@ArchIgnore`를 담은 `@Inherited` annotation이 있어도 건너뜁니다. ArchUnit과 마찬가지로 superclass에 직접 붙은 `@ArchIgnore`는 효과가 없습니다. JUnit 4 runner(`@RunWith(ArchUnitRunner.class)`)로 실행되는 class는 class나 member에 직접 붙은 `@ArchIgnore`만 읽지만, ArchUnit Lens는 모든 class에 meta-annotation, interface, `@Inherited` annotation을 따라가는 JUnit 5 방식을 적용하므로, 이런 class에서는 JUnit 4 실행이 보고하는 위반보다 경고가 적게 보일 수 있습니다. 이름만 같은 다른 annotation은 rule을 비활성화하지 않으며, annotation을 제거하면 PSI 갱신 후 다시 발견합니다.

스캔하는 Java source 파일에서 annotation이 ArchUnit의 `com.tngtech.archunit.junit.ArchTest`로 resolve되는 field와 method는 모두 발견하지만, 평가하는 것은 initializer가 rule call chain이거나 ArchUnit 사전 정의 rule인 `static final` field뿐입니다. field는 `ArchRule`로 선언해야 하며, layer rule과 onion rule의 field는 `private`이고 다른 코드가 그 field로 rule을 바꿀 수 없으면 `LayeredArchitecture`나 `OnionArchitecture`로 선언해도 됩니다(위 onion rule 항목 참고). ArchUnit은 실행하지만 ArchUnit Lens가 평가하지 않는 나머지 선언은 Rule Overview에 미지원으로 표시만 되며, 어떤 형태인지 알려 주는 reason과 힌트가 함께 나옵니다. `@ArchTest` method, `@ArchTest ArchTests` field(rule library 포함. 포함된 class의 rule은 포함하는 test class의 범위로 실행되며, 그 member는 class가 프로젝트의 Java source에 있고 제외되지 않았을 때만 표시됩니다), `static`이나 `final`이 아닌 field, `ArchRule`의 하위 타입(`ClassesShouldConjunction` 등)이나 `ArchRule`이 아닌 타입으로 선언된 field, `private`이 아니거나 같은 파일의 다른 코드가 쓰거나 코드를 생성할 수 있는 annotation이 붙은 `LayeredArchitecture`·`OnionArchitecture` field, initializer가 없거나 다른 field 참조이거나 cast 또는 조건 연산식으로 감싸져 있거나 call chain이 아닌 field가 여기에 해당합니다. 이 선언들은 editor warning을 만들지 않습니다. 여러 형태에 해당하면 method, `ArchTests` field, 다른 타입, `static` 아님, `final` 아님, `ArchRule` 하위 타입, 다른 코드가 바꿀 수 있는 layer·onion rule, initializer 순서에서 처음 해당하는 형태를 reason으로 표시합니다. annotation이 ArchUnit의 `@ArchTest`로 resolve되지 않으면(예: `archunit-junit` 누락) 지금처럼 그 annotation이 붙은 field 중 평가할 수 있는 것은 읽지만 다른 항목은 추가하지 않습니다. 이런 member와 `@ArchIgnore`로 제외한 member는 대신 개수를 세어, Rule Overview의 스캔 진단에 각각 한 줄로 표시하고, 발견된 rule이 없는 overview에서는 가능한 원인으로 알려 줍니다.

`resideInAPackage(...)` / `resideInAnyPackage(...)`와 class selector·condition `resideOutsideOfPackage(...)` / `resideOutsideOfPackages(...)`의 package identifier는 ArchUnit 1.4.1 `PackageMatcher`와 같은 의미로 해석합니다. `..service.*`, `com.example.(*)..`, `..[api|web]..`처럼 `*`, 중간의 `..`, `(*)` / `(**)` capture group, `[a|b]` alternation을 사용할 수 있습니다. ArchUnit이 rule 생성 시점에 거부하는 identifier가 있으면 rule 전체를 metadata로만 보존하고 Rule Overview에 `invalid package identifier` reason을 표시합니다.

범위 값 하나라도 해석할 수 없으면 rule 전체를 metadata로만 보존하며, 혼합 배열에서 알 수 없는 원소를 버리지 않습니다. 비어 있지 않은 `locations`나 `classes`, 사용자 정의이거나 해석할 수 없는 `importOptions` class, `wholeClasspath = true`도 정확한 import 대상을 정적 package scope만으로 보장할 수 없어 metadata로만 보존합니다. Location provider나 import option은 실행하지 않습니다. `ImportOption.DoNotIncludeTests` 같은 ArchUnit 기본 import option을 쓰는 rule은 live로 평가하며, 모든 build 구조에서 option이 포함하는 파일에만 경고합니다. 따라서 `DoNotIncludeTests`에서는 `src/test/java`의 파일에 경고하지 않고, `src/integrationTest/java`처럼 어느 쪽인지 판정할 수 없는 파일에는 `DoNotIncludeTests`와 `OnlyIncludeTests` 모두 경고하지 않습니다. [기본 import option](docs/rule-support-matrix.md#built-in-import-options)을 참고하세요. rule의 범위는 그 rule을 실행하는 test class 범위의 합집합입니다. 범위를 증명할 수 없는 test class는 아무것도 더하지 않고, 증명할 수 있는 test class가 하나도 없으면 rule을 metadata로만 보존합니다. ArchUnit Lens가 실행하는 test class를 찾지 못한 rule은 평가하지 않습니다. ArchUnit은 `@AnalyzeClasses`가 있는 class에서만 `@ArchTest` member를 실행하기 때문입니다. 경고를 내지 않고, Rule Overview에는 **실행 경로 미확인**으로 별도 그룹에 표시하며 개수와 필터도 따로 둡니다. gutter 아이콘도 같은 상태를 보여 줍니다. ArchUnit Lens는 project의 Java source root에 있고 scan 제외 대상이 아닌 Java 소스 파일에서만 test class를 읽으므로, Kotlin test class, library의 compiled test class, 제외된 디렉터리의 Java test class, 상속된 meta-annotation으로만 test class가 되고 `@ArchTest` member를 선언하지 않은 subclass, type, retention, meta-annotation을 해석할 수 없는 annotation을 거쳐야만 `@AnalyzeClasses`에 닿을 수 있는 class만 실행하는 rule은 미확인으로 남습니다. 평가하려면 `@AnalyzeClasses`가 있는 Java test class에서 rule class를 상속하거나 `@ArchTest ArchTests.in(...)` field로 포함하세요. rule class에 `@AnalyzeClasses`를 직접 붙일 수도 있지만, 그러면 그 class가 독립된 test class가 되어 build에서 ArchUnit도 그 범위로 실행합니다. rule lint는 이런 rule도 계속 검사합니다. 사례와 한계는 [실행 범위 근거 문서](docs/issue-172-execution-scope-evidence.md)를 참고하세요.

## Rule Overview

오른쪽 tool window bar에서 **ArchUnit Lens**를 열면 발견된 rule을 확인할 수 있습니다. overview에는 지원/미지원 `@ArchTest` field와 method filter, 검색, source navigation, 현재 파일 기준 보기, subject/unsupported reason grouping, reason, scan metrics, package cache metrics가 표시됩니다. scan exclusion 때문에 건너뛴 indexed candidate 파일이 있으면 스캔 진단(**진단**을 선택했을 때 표시)에 그 수를 generated source root의 파일과 제외 디렉터리의 파일로 나누어 한 줄 더 표시하며, `ArchUnit Lens scan completed` debug 로그에도 같은 수를 기록합니다([문제 확인](#문제-확인) 참고). ArchUnit은 컴파일된 클래스만 분석하므로, 프로덕션 또는 테스트 Java source root 아래의 Java 파일만 rule source와 inspection 대상이 됩니다. resource 디렉터리의 템플릿이나 source root가 아닌 테스트 데이터 디렉터리처럼 그 밖에 있는 rule candidate는 무시하며, 스캔 진단에 그 수를 한 줄 더 표시합니다. 스캔은 제외 설정을 적용하기 전에 source root 밖의 후보를 무시 수에 집계합니다. 제외 디렉터리에 있는 후보도 source root 밖에 있으면 무시 수에 포함됩니다. 경고가 보이지 않으면 해당 디렉터리가 source root로 표시되어 있는지 확인하세요.

각 rule은 `Class.member` 형태로 표시합니다. package를 뺀 선언 class 이름 뒤에 member 이름을 붙이고, 중첩 class는 `.`으로 잇고(`Outer.Inner.rule`), `@ArchTest` method에는 `()`를 붙입니다. overview에 있는 두 rule class의 단순 이름이 같으면 둘 다 package를 붙여 `com.a.ArchitectureTest.services_x`, `com.b.ArchitectureTest.services_x`처럼 표시합니다. local class나 anonymous class의 rule은 member 이름만 표시합니다. 두 module처럼 두 파일이 같은 package에 같은 class를 선언하면 `ArchitectureTest.services_x [app]`처럼 이름 뒤에 선언한 module을 붙입니다. 검색은 상세 화면에 표시된 그대로의 rule 이름(member 이름만으로도 찾을 수 있음), 대상, polarity, scope, 대상 조건, 위반 조건, 이유, 지원 상태, rule 파일 이름을 대상으로 합니다. 그래서 상세 화면에서 복사한 `resideInPackages(..svc..)` 같은 조건으로 해당 rule을 찾을 수 있습니다. 검색어와 **지원**, **미지원**, **진단** filter를 바꾸면 다시 스캔하지 않고 마지막 스캔 결과를 다시 거릅니다. tool window가 보이는 동안에는 Java 소스를 수정하면 **새로고침** 없이 잠시 후 목록과 상세 내용에 반영되고, 숨겨져 있는 동안 수정한 내용은 다시 표시될 때 반영됩니다. 선택한 rule은 갱신과 filter 변경 후에도 선택된 상태로 남으며, 선택한 rule이 목록에서 사라졌을 때만 접히지 않은 rule 파일의 첫 번째 rule을 선택합니다. 같은 이름의 field와 `@ArchTest` method도 따로 선택됩니다.

맨 위 toolbar에는 **새로고침**, **현재 파일만**, **지원**·**미지원**·**실행 경로 미확인** filter와 **진단**이 들어 있는 **필터** drop-down, **Expand All**과 **Collapse All**, **소스 열기**, **이 rule의 위반 찾기**, **진단 복사**가 있습니다. 버튼은 tooltip으로 이름을 보여 주는 아이콘이라 좁은 측면 tool window에도 들어가며, 그보다 더 좁아져 들어가지 않는 버튼은 toolbar의 overflow 버튼 뒤로 옮겨집니다. toolbar 아래에는 검색 field와 요약이 있고, 그 아래에 rule과 선택한 rule의 상세 화면이 있습니다. 오른쪽처럼 tool window가 너비보다 높이가 크면 위아래로, 그렇지 않으면 좌우로 배치됩니다. filter 값은 전과 같이 설정에 저장됩니다.

rule은 rule 파일 tree로 나열됩니다. 표시되는 rule을 선언한 파일마다 표시 중인 rule 수와 함께 한 행으로 나오고, 파일은 이름의 알파벳 순서로, 각 파일 아래의 rule은 표시된 이름의 알파벳 순서로 정렬됩니다. 표시되는 두 파일의 이름이 같으면 각 파일 행에 파일의 디렉터리를 붙이고, 두 파일의 module이 다르면 그 앞에 module도 붙입니다. 접은 rule 파일은 갱신 후에도 접힌 상태로 남습니다. 각 rule 행은 rule 파일 gutter와 같은 아이콘으로 시작합니다. live rule에는 녹색 체크, 평가하지 않는 rule에는 일시정지 아이콘이 붙고, 평가하지 않는 rule의 행 끝에는 그 이유가 회색으로 표시됩니다. metadata-only rule은 미지원 이유를, 실행하는 test class가 없는 rule은 `실행 경로 미확인`을 보여 줍니다. tool window가 좁아 이유가 잘리면 행의 tooltip에서 전체 상태를 볼 수 있습니다. tree 위의 요약은 검색어와 filter로 가려진 rule까지 포함해 마지막 스캔의 모든 rule을 셉니다. 전체 rule 수와 live, metadata-only, 실행 경로 미확인 rule 수를 표시하고, 이어서 rule을 평가하지 못하게 하는 이유 중 가장 많은 다섯 가지를 rule 수와 함께 표시합니다(나머지는 tooltip에 나열). filter가 rule을 가리면 표시 중인 rule 수도 함께 표시합니다. 발견된 rule이 없으면 요약은 숨겨지고 상세 화면이 이유를 설명합니다.

선택한 rule의 상세 화면은 코드로 이동하는 link로 시작합니다. **…의 rule로 이동**은 rule을 선언한 field나 method를 엽니다. 이유가 호출을 가리키는 metadata-only field(인자 수가 다르거나, 지원하지 않는 인자이거나, 해석되지 않는 symbol)는 **평가하지 못하는 호출로 이동**으로 그 호출을 열며, 아래의 rule 파일 강조와 같이 rule chain에서 그 이유에 맞는 호출이 하나로 정해지지 않으면 field를 엽니다. **test class …(으)로 이동**은 상속이나 포함으로 rule을 실행하는 test class를 최대 다섯 개까지 엽니다(상세 내용에는 모두 나열됩니다). 두 번 클릭, Enter, **Jump to Source**, **소스 열기**는 선택한 rule을 엽니다. rule 파일을 선택하면 그 파일이 표시하는 각 rule의 상세 내용과 파일을 여는 link가 나옵니다. rule 파일에서는 두 번 클릭과 Enter가 파일을 펼치거나 접고, **Jump to Source**와 **소스 열기**가 파일을 엽니다. link나 단축키가 아무것도 열지 못하면 link 위에 그 이유를 한 줄로 표시합니다. 편집으로 사라진 rule의 link는 아무것도 열지 않고 rule을 다시 읽으며, 편집기로 열 수 있는 파일에 있지 않은 코드는 그렇다고 알려 줍니다. **진단 복사**는 전과 같이 상태별로 묶은 같은 내용을 복사합니다.

**이 rule의 위반 찾기**는 선택한 rule에 대해 편집기가 표시하는 경고를 파일을 열지 않고 프로젝트의 모든 소스 파일에서 찾아 나열합니다. live rule에서만 쓸 수 있고, metadata-only rule, 실행 경로 미확인 rule, rule 파일에서는 쓸 수 없으며 IDE가 indexing하는 동안에도 쓸 수 없습니다. 검색은 그 rule 하나로 제한한 `ArchUnitLens` inspection 자체를 실행하므로, 편집기가 그 rule을 평가하는 파일(그 rule을 실행하는 test class의 scope에 드는 package 중 그 module classpath에 있고 scan exclusion과 import option을 거친 파일 가운데, inspection profile이 `ArchUnitLens` inspection을 켜 두고 highlighting level이 inspection을 포함하는 파일)만 정확히 확인하고 억제된 경고는 빼 줍니다. 그 scope의 package 밖에 있는 파일은 parsing하지 않고 건너뜁니다. 검색은 background에서 실행되고 진행 상황은 status bar에 표시되며, 거기서나 상세 화면의 **취소** link로 취소할 수 있습니다. IDE가 indexing하는 동안에는 기다리고, tool window를 닫으면 취소됩니다. 검색이 끝나면 rule의 상세 화면에 위반 수, 위반이 있는 파일 수, 확인한 파일 수가 나오고, 그 아래 tree에 파일별로 경고가 행 번호, 위반 내용과 함께 나옵니다. 경고의 tooltip에는 경고 전체 내용이 나옵니다. Enter나 두 번 클릭은 경고를 열고 파일을 펼치거나 접으며, **Jump to Source**는 둘 다 엽니다. 검색을 시작한 뒤 소스를 고치거나 프로젝트 구조나 설정이 바뀌면 결과가 최신이 아닐 수 있다고 표시하고, **다시 검색**으로 다시 찾을 수 있습니다. 설정에서 그 rule의 family를 끄면 편집기가 그 경고를 하나도 보고하지 않으므로, 검색하지 않고 상세 화면에 그렇다고 표시합니다. 검색은 프로젝트의 모든 Java 파일을 읽으므로 큰 프로젝트에서는 시간이 걸릴 수 있습니다.

**Current file only**를 켜면 선택한 Java 편집기를 자동으로 따라가며 그 파일에 적용되는 rule, 즉 파일의 package가 범위에 들고 파일이 그 module classpath에 있는 test class가 실행하는 rule을 표시합니다. Java가 아닌 파일을 선택하거나 모든 편집기를 닫으면 전체 프로젝트 rule을 표시하고 선택한 Java package가 없음을 표시합니다.

![Rule Overview의 signature-aware code-access rule](docs/images/issue-50-signature-code-access-overview.png)

### Rule 파일의 rule 상태

rule을 선언한 Java 파일에서는 발견된 `@ArchTest` field와 method 이름 옆 gutter에 아이콘이 표시됩니다. live rule에는 초록색 체크(`InspectionsOK`), metadata-only rule에는 일시정지 아이콘(`InspectionsPause`)이 붙습니다. live rule은 편집 중 warning을 보고할 수 있지만, [설정](#설정)에서 해당 rule family를 끄면 보고하지 않습니다. tooltip에는 Rule Overview와 같은 상태, subject, scope 줄이 unsupported reason을 포함해 표시되고, 평가하지 않는 선언 형태이면 힌트도 표시되며, 아이콘을 클릭하면 Rule Overview가 열리고 해당 rule을 선택합니다. 현재 overview 필터나 검색어 때문에 목록에 없으면 대신 상세 영역에 그 사실을 표시합니다. reason이 ArchUnit Lens가 평가할 수 없는 호출을 가리키고(인자 수 불일치, 지원하지 않는 인자, resolve할 수 없는 symbol, 또는 알 수 없는 메서드, 지원하지 않는 위치, subject, rule polarity의 메서드, 지원하지 않는 조합, 다른 호출 앞의 rule modifier, chain이 끝나는 호출처럼 rule chain을 막는 호출) rule chain에서 그 reason에 맞는 호출이 정확히 하나이면, 그 호출의 method 이름부터 닫는 괄호까지에 reason을 담은 information 수준 highlight도 붙습니다. 호출을 가리키지 않는 포괄적인 reason인 지원하지 않거나 모호한 rule chain이나 맞는 호출이 없거나 둘 이상인 reason은 field에만 표시합니다. Java source root 밖에 있거나 스캔에서 제외된 rule 파일에는 아이콘과 highlight가 표시되지 않습니다. 아이콘은 스캔에서 발견한 `@ArchTest` field와 method에만, 호출 highlight는 평가 대상 선언인 field에만 표시됩니다. 상태와 scope는 rule을 실행하는 테스트 클래스의 scope까지 포함해 Rule Overview, inspection과 같습니다. 아이콘은 inspection과 같은 프로젝트 스캔을 사용하며, IDE가 rule 파일을 다시 highlight할 때 갱신됩니다. 예를 들어 다른 파일을 편집해 rule을 실행하는 테스트 클래스가 바뀌어도 갱신됩니다. [설정](#설정)의 **Rule 파일에 평가 상태와 미지원 호출 표시**로 끌 수 있고, 아이콘만 숨기려면 **Settings | Editor | General | Gutter Icons**를 사용합니다.

### Rule 파일의 rule 결함

두 번째 inspection인 **ArchUnit rule 결함**(Settings | Editor | Inspections | 아키텍처)은 발견된 `@ArchTest` field의 initializer에서 rule 자체의 결함을 보고합니다. 대상 코드는 평가하지 않고 **ArchUnit Lens** inspection과 독립적이므로 둘 중 하나만 끌 수 있습니다. resolve된 코드로 증명할 수 있는 것만 보고합니다. 호출이 ArchUnit 메서드로 resolve되어야 하고, literal이나 compile-time 상수가 아닌 인자, resolve되지 않는 타입, resolve되지 않는 retention은 보고하지 않습니다. Error는 ArchUnit이 rule을 만들거나 평가할 때 거부한다는 뜻이고, warning은 rule은 실행되지만 지정한 대상과 일치할 수 없다는 뜻입니다. 각 검사의 수준은 고정되어 있으며 inspection profile을 따르지 않습니다.

- Error: `resideInAPackage(...)` 등 package identifier를 받는 자리에 ArchUnit이 거부하는 identifier(`"com...service"`, `"com.(..)"` 등)를 쓴 경우
- Error: `areAnnotatedWith`/`beAnnotatedWith`, 그 부정형, meta-annotation 형태에 `@Retention(SOURCE)` annotation을 class literal로 쓴 경우. ArchUnit이 rule을 만들 때 거부합니다. Warning: 같은 annotation을 이름으로 쓴 경우. Rule이 찾지 못합니다.
- Warning: ArchUnit이 binary name(`com.example.Outer$Nested`)으로 비교하는 자리에 중첩 타입을 점 표기(`"com.example.Outer.Nested"`)로 쓴 경우. Quick fix가 binary name으로 바꿉니다.
- Weak warning: `callMethod`, `accessField`, `getField`, `setField`에 정확히 지정한 owner가 final이 아니고 하위 타입이 있는 경우. ArchUnit은 receiver의 정적 타입을 owner로 기록하므로 하위 타입을 통한 접근을 놓칩니다. 메시지에 이를 포함하면서 owner만 넓히는 형태가 표시됩니다. 예를 들어 `JavaCall.Predicates.target`을 쓰는 `callMethodWhere(target(rawParameterTypes(...)).and(target(owner(assignableTo(...)))).and(target(name(...))))`는 rule의 parameter type을 그대로 유지합니다. `java.lang.Object`만 선언한 메서드는 javac가 그 호출의 owner를 `Object`로 기록하므로 보고하지 않습니다.

`static final`이 아닌 `@ArchTest` field는 올바른 ArchUnit 코드이므로 rule 결함이 아닙니다. Rule 파일의 gutter 아이콘이 ArchUnit Lens가 평가하지 않는다는 사실을 reason, 힌트와 함께 보여 줍니다([Rule 파일의 rule 상태](#rule-파일의-rule-상태) 참고). Lint는 그 field의 rule도 검사합니다.

검사별 대상 메서드와 한계는 [support matrix](docs/rule-support-matrix.md#rule-lint)에 정리되어 있습니다.

### 경고가 나타나거나 나타나지 않는 이유 확인

클래스에 경고가 표시되거나 표시되지 않는 이유를 보려면 캐럿을 클래스 안에 두고 **Code | ArchUnit Rule 평가 설명**을 실행합니다(에디터 컨텍스트 메뉴와 **Find Action**에도 있습니다). 팝업은 inspection이 이 파일에서 평가하는 rule마다 캐럿 위치 클래스에 대한 단계를 보여 줍니다. rule을 실행하는 테스트 클래스의 범위(`scope`), selector의 각 노드(`that`), condition의 각 노드(`should`)가 `✔`(성립), `✘`(성립하지 않음), `?`(판정 불가)로 표시되고, 읽은 package나 이름, 또는 annotation이나 상위 타입이 해석되지 않는 것처럼 판정할 수 없는 이유가 함께 나옵니다. rule의 마지막 줄은 inspection의 처리 결과입니다. 선택되지 않음, 판정할 수 없는 단계가 있어 판정 보류, 만족, 경고, 상수 조건 때문에 javac가 제거하는 클래스이거나 그 멤버라서 평가하지 않음 중 하나입니다. member rule은 subject가 선택하는 클래스의 멤버마다 이 단계를 보여 주며, 언어가 정한 암묵적 멤버와 `codeUnits()`의 static initializer도 포함합니다. `noFields()` 같은 negative member rule은 condition을 쓰인 그대로 `should not` 아래에 보여 주고, `noClasses()` 같은 negative class rule은 선택된 클래스가 만족해야 하는 부정을 보여 줍니다. code access rule과 dependency rule은 접근마다 판정하므로 selector 다음에 inspection이 이 클래스 자체 코드에 보고하는 경고 수와 그중 억제된 수를 보여 줍니다. 평가한 rule 아래에는 프로젝트의 나머지 rule을 이 파일에서 건너뛴 이유와 함께 나열합니다. 범위 밖, package selector가 이 package를 제외함, 이 파일을 import하는 테스트 클래스가 없음, [설정](#설정)에서 꺼진 rule family, reason이 있는 metadata-only rule, execution path 미확인 중 하나입니다.

설명은 inspection과 같은 평가를 UI 스레드 밖에서, 요청할 때만 실행합니다. inspection 자체는 아무것도 기록하지 않습니다. inspection profile이 이 파일에서 **ArchUnit Lens** inspection을 끄거나 파일의 highlighting level이 inspection을 건너뛰면, 에디터가 경고를 표시하지 않으므로 팝업도 그렇다고 알리고 평가하지 않습니다. IDE가 인덱싱하는 동안에는 평가하지 않고 인덱싱 중이라고 알려 줍니다([#181](https://github.com/SeongHo5/archunit-lens/issues/181)).

### 경고가 없어도 규칙을 지킨 것이 아닐 때

경고가 없는 Java 파일은 ArchUnit Lens가 rule을 평가했을 때만 rule을 지킨 것입니다. 파일에 적용되는 rule을 평가하지 못하면 에디터 위쪽 배너가 그 이유를 알려 줍니다([#182](https://github.com/SeongHo5/archunit-lens/issues/182)).

| 상태 | 배너 |
| --- | --- |
| 적용되는 rule이 모두 metadata-only | 이 파일에 적용되는 rule N개를 ArchUnit Lens가 평가하지 않으며, ArchUnit 테스트만 검사합니다. |
| 적용되는 rule 일부가 metadata-only | 이 파일에 적용되는 rule N개 중 M개를 ArchUnit Lens가 평가하지 않습니다. |
| 판정 보류 | 타입, annotation 등 소스만으로 판정할 수 없는 사실이 있어 이 파일 일부에서 rule N개의 판정을 보류했습니다. |
| Java source root 밖 | ArchUnit Lens가 이 패키지를 scope에 포함하는 rule N개를 평가하지 않습니다. ArchUnit은 빌드가 이 파일을 class로 컴파일하고 ArchUnit 테스트가 그 class를 import할 때만 검사합니다. |
| inspection 꺼짐 | inspection profile 또는 highlighting level이 이 파일에서 inspection을 껐습니다. |
| 인덱싱 중 | IDE가 인덱싱하는 동안 rule을 평가하지 않습니다(인덱싱 전에 inspection이 rule을 평가하던 파일에만 표시하며, 인덱싱 뒤에도 평가하지 않는 파일에는 아무것도 표시하지 않습니다). |

배너가 나오지 않는 경우까지 포함한 전체 목록은 [What "no warning" can mean](docs/evaluation-model.md#what-no-warning-can-mean)(영문)에 있습니다. 파일에 적용되는 rule을 모두 평가했다면 경고 여부와 관계없이, 또 적용되는 rule이 없으면 배너를 표시하지 않습니다. 판정 보류는 에디터의 inspection 실행 결과를 그대로 쓰고 실행이 끝날 때 갱신하므로 배너가 평가를 더 하지 않습니다. selector나 condition을 판정할 수 없었던 class rule과 member rule, selector를 판정할 수 없었던 code access rule, 그리고 상위 타입이 resolve되지 않는 class나 owner를 알 수 없는 access처럼 target을 판정할 수 없었던 dependency rule과 access rule(일부 class만 허용하는 rule 포함)을 셉니다. 대상이 해석되지 않는 접근은 세지 않습니다. 배너에는 캐럿 위치 클래스의 **평가 설명**, **Current file only**를 켠 Rule Overview를 여는 **이 파일의 rule 보기**, **다시 표시 안 함** 링크가 있습니다. 다시 켜려면 [설정](#설정)에서 **적용되는 rule을 평가하지 못한 Java 파일 위쪽에 배너 표시**를 켭니다.

Rule Overview에서 live rule의 상세에는 **알려진 사각지대**가 나옵니다. javac가 생성해 ArchUnit은 검사하지만 ArchUnit Lens는 평가하지 않는 코드입니다. 예를 들어 enhanced `for`의 `Iterable.iterator()`, `Iterator.hasNext()`, `Iterator.next()` 호출(그 호출을 지정한 rule에 한함), boxing과 unboxing의 `Integer.valueOf(int)`, `Integer.intValue()` 호출과 다른 wrapper class의 같은 호출, bound method reference의 `Objects.requireNonNull(Object)`, `int.class`의 `TYPE` field 읽기, `assert`의 `$assertionsDisabled` 읽기와 `AssertionError` 생성자, try-with-resources의 `Throwable.addSuppressed(Throwable)`, enum `switch`의 `values()`와 `ordinal()` 호출, 그리고 모든 `accessField` rule에서 선언에서 초기화한 field에 쓰는 코드가 있습니다. dependency rule에는 diamond anonymous class의 추론된 type argument, inner class의 enclosing instance(`this$0`), 합쳐진 record `switch` case의 nested pattern이 나옵니다. access rule에는 inner, local, anonymous class의 `this$0`과 `val$x` field 접근, `assert`의 `$assertionsDisabled` 읽기, bridge method가 하는 호출이 나옵니다. 일부 class만 허용하는 rule에는 `java.lang`과 `java.lang.annotation`을 허용하지 않을 때 소스에 적지 않아도 class가 갖는 JDK 타입이, `java.lang`과 `java.util`을 허용하지 않을 때 javac가 추가하는 JDK 호출이 나옵니다. member rule에는 `methods().should().bePublic()`의 enum `$values()`처럼 javac가 source element 없이 생성하는 member가 나오며, subject가 선택하고 selector와 condition이 받아들이지 않을 수 있는 것만 나옵니다. 영향을 받는 호출, field, dependency, member 선언을 condition에 지정한 rule에만 나옵니다. class는 이름으로만 구분하므로, javac가 생성하지 않는 `java.util.Map`의 `values()`나 stream의 `iterator()`에는 나오지 않습니다. [ArchUnit과 알려진 차이](docs/rule-support-matrix.md#known-differences-from-archunit)를 참고하세요.

### 경고 억제

IDE의 억제는 ArchUnit 테스트 결과에 영향을 주지 않습니다. `@SuppressWarnings("ArchUnitLens")`나 statement 앞의 `//noinspection ArchUnitLens` 주석 등으로 `ArchUnitLens` 또는 `ArchUnitLensRuleLint`를 억제하면 에디터의 경고만 숨겨집니다. ArchUnit 테스트는 여전히 위반을 보고하고, 결함이 있는 rule도 쓰인 그대로 남습니다. ArchUnit Lens는 freeze store, `archunit_ignore_patterns.txt`, 모든 위치의 `@ArchIgnore`를 읽지 않아 ArchUnit 테스트가 받아들이는 위반에도 경고가 남을 수 있고, 그 한 곳을 조용히 하려면 억제가 필요하므로 두 inspection 모두 플랫폼의 억제 동작을 그대로 제공합니다. 이 차이가 보이도록 세 번째 inspection인 **억제된 ArchUnit Lens 경고**(`ArchUnitLensSuppression`, weak warning)가 두 id 중 하나를 실제로 효과가 있는 형태로 억제한 위치를 표시합니다. `ArchUnitLens`를 억제해도 이 알림은 숨겨지지 않습니다. 숨기려면 `ArchUnitLensSuppression`을 억제하거나 inspection을 끄세요. 해당하는 형태는 [support matrix](docs/rule-support-matrix.md#suppression)에 정리되어 있습니다.

## Quick Fix

모든 warning은 rule의 요구 사항, 위반 내용, reason을 차례로 보여 줍니다.

```text
ArchUnit rule 'ArchitectureRules.services_end_with_service': classes that reside in a package '..service..' should have simple name ending with 'Service'
'resideInPackages(..service..)'에 해당하는 클래스는 'haveSimpleNameEndingWith(Service)'을(를) 만족해야 합니다
클래스 이름이 'Service'로 끝나지 않습니다
이유: keep names uniform
```

첫 줄은 rule을 `Class.member` 형태로 표시하고, 그 rule이 요구하는 내용을 ArchUnit이 테스트 실패 때 출력하는 rule description 그대로(`because` reason은 빼고) 영어로 씁니다. `as(...)`로 설명을 준 rule은 그 설명을 씁니다. 둘째 줄은 같은 요구 사항을 한국어로 풀어 쓰며, selector와 condition은 Rule Overview와 같은 표기로 씁니다. 배열 parameter 타입을 쓴 `callMethod(...)`처럼 ArchUnit Lens가 아직 ArchUnit의 문구를 모르는 selector나 condition이 있는 rule과 `as(...)`의 설명이 literal이 아닌 rule은 첫 줄에 이 한국어 요구 사항을 쓰고 둘째 줄은 없습니다. ArchUnit 문구로 쓰는 selector와 condition은 [support matrix](docs/rule-support-matrix.md#warning-text)에 정리되어 있습니다. 그다음 줄은 강조된 코드가 rule을 어떻게 위반했는지 알려 주고, 마지막 줄은 rule에 `because` reason이 있을 때 그 reason을 보여 줍니다. 메시지 안의 코드는 작은따옴표로 감쌉니다. warning마다 그 rule로 가는 **Go to ArchUnit rule**을 붙입니다. 여러 rule이 같은 요소에서 같은 위반을 보고하면 warning 하나로 합칩니다. 이 warning은 각 rule의 요구 사항 줄로 시작하고, 위반 내용을 한 번만 보여 주며, 각 rule의 `because` reason을 `'ArchitectureRules.a'의 이유: ...` 형태로 표시하고, rule마다 **Go to ArchUnit rule**을 붙입니다. 이 rule 중 두 rule의 `Class.member` 이름이 같으면 둘 다 package를 붙여 표시합니다. 일부 위반에는 직접 수정 action도 붙습니다.

- class suffix 누락 -> 필요한 suffix를 붙이도록 class 이름 변경. annotation이나 `and()` selector, `andShould()` 조건을 쓰는 class convention을 포함해 실패한 조건이 `haveSimpleNameEndingWith(...)`인 모든 rule에 붙습니다. 한 rule에서 여러 조건이 실패하면 suffix warning에만 이름 변경이 붙고, `haveSimpleNameStartingWith(...)`처럼 클래스 이름을 다른 방식으로도 검사하는 rule과, `theClass(...)`나 `noClass(...)`가 class를 문자열로 지정해 이름 변경을 따라가지 못하는 rule에는 붙지 않습니다. `-Impl`처럼 붙이면 Java identifier가 되지 않는 suffix에는 navigation만 붙습니다. 이름을 바꾼 뒤 다른 rule은 확인하지 않으므로, 새 이름이 다른 rule을 어기면 그 rule이 평소처럼 warning을 표시합니다.
- forbidden annotation, `classes()` rule이나 positive member rule(`members()`, `fields()`, `codeUnits()`, `methods()`, `constructors()`)에서 `orShould()` 밖에 쓴 `notBeAnnotatedWith(...)`/`notBeMetaAnnotatedWith(...)`, 조건이 `beAnnotatedWith(...)`나 `beMetaAnnotatedWith(...)` 하나뿐인 `noClasses()` rule이나 negative member rule(`noMembers()`, `noFields()`, `noCodeUnits()`, `noMethods()`, `noConstructors()`) 위반 -> 금지된 annotation을 지니는 annotation마다 warning을 표시하고, fix는 그 annotation을 제거
- rule에 중첩 타입을 점 표기로 쓴 경우(rule 결함 inspection) -> 문자열을 binary name으로 변경

제거는 적용해도 같은 rule의 다른 조건이 실패하지 않을 때만 제공하므로, annotation을 요구하는 조건이 있는 rule에는 제공하지 않습니다. 조건이 둘 이상이면 금지된 annotation을 지니는 annotation이 하나뿐일 때만 제거할 수 있습니다. 여러 rule이 함께 쓰는 warning은 모든 rule이 제공하는 fix만 제공합니다.

dependency 위반은 navigation/explanation 중심입니다. 플러그인은 import나 아키텍처 의존성을 자동으로 바꾸지 않습니다.

익명 클래스, `package-info` 클래스, record accessor 같은 암묵적 멤버에 대한 warning은 navigation만 제공합니다. 이름을 바꿀 선언이나 제거할 annotation이 소스에 없기 때문입니다. 그래서 suffix rule처럼 package selector만 있는 class rule은 해당 package의 모든 익명 클래스에도 warning을 표시합니다. ArchUnit에서도 이 rule은 실패합니다. `classes()`나 `noClasses()` rule에서 익명 클래스를 제외하려면 selector에 `.and().areNotAnonymousClasses()`를 추가하세요. member rule에는 익명 클래스나 로컬 클래스를 제외하는 지원 형태가 없습니다. `areDeclaredInClassesThat().areNotAnonymousClasses()`를 쓰면 rule이 metadata-only가 되므로, 대신 `haveSimpleNameEndingWith(...)`처럼 지원되는 selector로 선언 클래스를 좁히세요(익명 클래스의 단순 이름은 빈 문자열입니다). `package-info.java`의 패키지 이름에 표시된 warning은 package에 둘 수 없는 `@SuppressWarnings`로는 억제할 수 없습니다. 대신 ArchUnit Lens가 이 위치에 억제 동작 **package 문에 대해 억제**(영문 IDE에서는 Suppress for package statement)를 제공하며, 이 동작은 package 문의 annotation보다 앞에 `//noinspection ArchUnitLens` 주석을 씁니다. 같은 주석을 직접 써도 지원하는 모든 IDE 버전에서 warning이 숨겨지고, 억제 알림 inspection이 이 주석을 표시합니다([#327](https://github.com/SeongHo5/archunit-lens/issues/327)). 플랫폼의 억제 동작은 package 문 안에서는 제공하지 않습니다. IntelliJ IDEA 2026.2부터는 package 문을 문서화 가능한 요소로 다루므로 package 문 앞의 doc 주석 `/** @noinspection ArchUnitLens */`도 이 warning을 숨기며(2025.3, 2026.1에서는 숨기지 않음), 이 버전에서는 알림이 이 주석을 표시합니다. 모든 버전에서 `classes()`나 `noClasses()` rule에서 `package-info`를 제외하려면 selector에 `.and().doNotHaveSimpleName("package-info")`를 추가하세요.

## 알려진 한계

ArchUnit Lens는 ArchUnit rule이나 사용자/프로젝트 코드를 실행하지 않습니다. 현재 다음에는 live warning을 만들지 않습니다.

- custom `ArchCondition`, `DescribedPredicate`, helper method, rule-side lambda
- method-style `@ArchTest` rule, `@ArchTest ArchTests` 포함, `static final`이 아니거나 initializer가 rule call chain이 아닌 것처럼 평가하지 않는 형태의 `@ArchTest` field(Rule Overview에 표시만 함)
- Kotlin ArchUnit rule 파일(Rule Overview에 나오지 않음)과 Kotlin target 파일(rule을 위반한 Kotlin class에도 warning이 없음). Java와 Kotlin 소스가 함께 있는 프로젝트에서도 Java 파일은 그대로 검사하며, Java 코드가 Kotlin class를 참조하는 부분도 Java class 참조와 똑같이 찾습니다. 다만 Kotlin class에서 알 수 있는 것은 library에 있는 것도 이름과 package뿐입니다. layer rule과 onion rule, 그리고 target이 package나 이름만 읽는 dependency rule과 access rule은 이것으로 판정하고, `areInterfaces()`나 `areAnnotatedWith(...)` 같은 target은 Kotlin class에 경고하지 않습니다.
- import, Javadoc, local variable 타입, cast 등 source에만 있는 reference의 dependency 경고. ArchUnit이 보지 않기 때문입니다.
- 상수 조건 때문에 javac가 제거하는 코드의 dependency·access 경고. 예를 들어 `static final boolean DEBUG = false`일 때 `if (DEBUG)`의 본문, `?:`에서 선택되지 않는 피연산자, `DEBUG && call()`의 `call()`은 class 파일에 남지 않습니다. 상수식이 아닌 조건이라도 javac의 code generator가 상수 피연산자 뒤에서 생성하지 않는 코드는 경고하지 않습니다. `if (call() && DEBUG)`의 본문, `call() && false` 뒤의 피연산자, 그런 조건을 가진 `while`·`for` 반복문의 본문과 update가 여기에 해당하며, 상수 앞의 피연산자는 계속 경고합니다. 그 밖의 상수식이 아닌 조건 아래의 코드도 계속 경고합니다([#344](https://github.com/SeongHo5/archunit-lens/issues/344)). 빈 `try` block처럼 javac가 코드를 생성하지 않는 `try` block의 `catch` 절도 컴파일되지 않으므로 경고하지 않습니다. class rule과 member rule은 이렇게 제거되는 `if` branch나 피연산자, 빈 `try` block의 `catch` 절 안에 선언한 local·anonymous class와 그 member를 평가하지 않습니다. javac가 그 class까지 제거하기 때문입니다(javac 25는 `if` branch와 `?:` 피연산자의 class를 여전히 씁니다). code generator만 건너뛰는 코드에 선언한 class는 javac가 쓰므로 계속 평가합니다.
- javac가 source expression 없이 생성하는 access 대부분에 대한 `callMethod`, `callConstructor`, `accessField` rule의 경고. enum `switch`의 case label 상수를 읽는 switch map, enhanced `for`의 iterator 호출, boxing과 unboxing, bound method reference의 null 검사, `int.class`, `assert`, try-with-resources의 `Throwable.addSuppressed(Throwable)`, enum이 자기 상수를 초기화하는 access가 여기에 해당합니다. 생성자나 생성자가 없는 class의 암시적 `super()`, anonymous class의 상위 class 생성자 호출, try-with-resources resource의 `close()`는 평가합니다([#139](https://github.com/SeongHo5/archunit-lens/issues/139)).
- 컴파일러가 생성한 member에만 있는 dependency 일부. diamond로 생성한 anonymous class의 추론된 type argument, inner·local·anonymous class 생성자가 받는 enclosing instance, local 또는 anonymous class가 다른 local class를 생성하기 위해서만 capture하는 변수가 여기에 해당합니다. bridge method, anonymous class 생성자의 parameter, capture한 변수의 field는 평가합니다([#251](https://github.com/SeongHo5/archunit-lens/issues/251)).
- resolve되지 않는 dependency reference와, 인자가 어떤 선언에도 맞지 않거나 대상에 접근할 수 없거나 static context에서 instance member를 쓰는 호출 및 field access(예: `int`를 받는 `Target` 생성자가 없을 때의 `new Target(1)`, 접근할 수 없는 메서드 호출, abstract class에 대한 `new`). 이들은 의도적으로 warning을 만들지 않습니다. 처리되지 않은 checked exception이 있는 호출이나 method reference처럼 그 밖의 컴파일되지 않는 코드는 계속 평가합니다.
- access `Where` predicate, exact access rule의 method reference, call graph, bytecode 분석, 완전한 literal class schema가 아닌 method/constructor access argument
- 위에 나열한 지원 selector와 condition 밖의 것을 쓴 member rule. 지원하는 selector와 condition은 ArchUnit이 선언한 모든 member subject에서, positive rule과 negative rule 모두 `andShould()`와 `orShould()`로 결합해 평가합니다.
- javac가 source element 없이 생성하는 member 대부분. enum의 `$values()`와 `$VALUES`, inner·local·anonymous class의 `this$0`과 `val$x`, `static` 블록이 없는 class의 static initializer, bridge method가 여기에 해당합니다. rule을 위반할 수 있는 member는 Rule Overview가 그 rule의 알려진 사각지대로 보여 줍니다([#159](https://github.com/SeongHo5/archunit-lens/issues/159)).
- 다른 condition과 결합한 dependency condition, code access condition과 결합한 class condition
- 사용자 정의 `ClassesTransformer`가 대상을 고르는 `all(...)`과 `no(...)` rule
- custom, dynamic, lambda를 포함한 helper-backed, unresolved 또는 그 밖의 미지원 sibling이 하나라도 포함된 condition tree

IDE가 인덱싱하는 동안(dumb mode)에는 ArchUnit Lens가 아무것도 평가하지 않으며, 인덱싱 전에 표시된 warning은 인덱싱이 끝날 때까지 갱신되지 않습니다. 자세한 내용은 [Caching and indexing](docs/evaluation-model.md#caching-and-indexing)(영문)을 참고하세요.

## 설정

**Settings | Tools | ArchUnit Lens**에서 rule family별 enable/disable, overview 표시, rule 파일 상태 표시, Java 파일의 [평가 상태 배너](#경고가-없어도-규칙을-지킨-것이-아닐-때), scan exclusion, 진단을 설정합니다. rule family 설정은 `that()` selector가 아니라 `should()` 뒤의 조건으로 rule을 끄며, 조건이 여러 family에 걸친 rule은 그 family가 모두 켜져 있을 때만 검사합니다. 예를 들어 `classes().that().resideInAPackage("..domain..").should().notBeAnnotatedWith(Entity.class)`는 **Annotation rules**만 따르므로 **Class naming rules**를 꺼도 계속 검사합니다. 각 설정이 다루는 조건은 설정 화면에, 어떤 설정이 어떤 rule을 다루는지는 [support matrix](docs/rule-support-matrix.md)에 정리되어 있습니다. generated source로 표시된 source root(예: Gradle이나 Maven import가 generated로 표시한 root, **Mark Directory as | Generated Sources Root**로 표시한 디렉터리)의 rule 파일은 exclusion 설정과 관계없이 스캔하지 않습니다. exclusion 설정(기본값 `generated`)에는 쉼표로 구분한 디렉터리 이름(예: `generated`)이나 디렉터리 순서(예: `build/generated`)를 추가합니다. 각 항목은 파일을 포함하는 가장 바깥 content root(보통 프로젝트 디렉터리)부터의 프로젝트 내부 경로에서 디렉터리 이름 전체가 일치할 때만 제외하므로, `generated`는 `build/generated/...`는 제외하지만 `regenerated/...`는 제외하지 않습니다. 그 content root보다 위의 디렉터리와 파일 이름은 비교하지 않습니다. rule family와 scan exclusion은 기본적으로 모든 프로젝트에 적용되며 IDE 설정에 저장됩니다. 프로젝트마다 다른 값을 쓰려면 **이 프로젝트의 rule family와 scan exclusion 사용**을 켜세요. 그러면 설정 화면의 family와 exclusion 항목이 그 프로젝트의 값을 편집하고, 값은 `.idea/archUnitLens.xml`(파일 기반 `.ipr` 프로젝트에서는 프로젝트 파일)에 저장되어 버전 관리로 팀과 공유할 수 있습니다. 프로젝트에서 이 설정을 켜거나 값을 바꾸기 전에는 이 파일에 아무것도 쓰지 않습니다. 자체 값이 없는 프로젝트에서 이 설정을 켜면 항목이 모든 프로젝트에 적용되는 현재 값으로 채워지므로, 켜는 것만으로는 검사 결과가 달라지지 않고 scan exclusion도 그대로 유지됩니다. Rule Overview, rule 파일, Java 파일 표시 설정은 항상 모든 프로젝트에 적용됩니다. Welcome 화면과 **Settings for New Projects**에서는 모든 프로젝트에 적용되는 값만 편집합니다. Rule family, rule 파일 상태 표시, scan exclusion 설정을 적용하거나 버전 관리로 `.idea/archUnitLens.xml`이 바뀌면, 값이 달라진 프로젝트의 활성 편집기 진단과 rule 파일 상태가 소스를 수정하지 않아도 갱신됩니다. 이미 열린 Rule Overview 패널의 표시·진단 필터도 동기화되며 scan exclusion이 바뀌면 목록을 갱신합니다. Inspection severity는 IntelliJ inspection profile을 기준으로 유지합니다.

## 호환성과 로컬 개발

- 플러그인 버전: `0.5.0`
- 지원 IDE: IntelliJ IDEA 2025.3(build 253) 이상. 지원 범위와 지원 종료 기준은 [호환성 정책](docs/compatibility-policy.md)에서 정합니다.
- Gradle toolchain과 GitHub Actions CI: JDK 21 사용
- ArchUnit reference source는 `gradle/libs.versions.toml`의 `archunit` 버전으로 고정하고 로컬 DSL 분석용으로만 풀어둡니다. ArchUnit은 플러그인 compile/runtime classpath에 올라가지 않습니다.
- ArchUnit이나 javac 버전에 따라 달라지는 판정은 프로젝트의 버전을 따릅니다. ArchUnit 버전은 rule을 실행하는 test class가 속한 module의 classpath에 있는 ArchUnit JAR(ArchUnit 1.5.1 이하 지원)에서, javac 버전은 module SDK(javac 8~25 지원. 그보다 새로운 JDK는 javac 25로 보고 검증되지 않음으로 표시)에서 읽습니다. exact `callMethod` rule, dependency rule, access rule, layer rule이 세는 method call, dependency rule과 layer rule이 세는 `catch` clause에 적용되고, dependency rule, access rule, layer rule 자체는 exact access rule을 포함해 1.0.1보다 오래된 ArchUnit에서 평가하지 않습니다. 버전을 읽을 수 없거나 ArchUnit이 1.5.1보다 새로우면 그 버전에 달린 판정만 알 수 없는 것으로 보고 경고하지 않습니다. Rule Overview는 rule마다 **판정 기준 버전**을 표시합니다. [Version-dependent verdicts](docs/rule-support-matrix.md#version-dependent-verdicts)를 참고하세요.

```sh
./gradlew runIde
```

검증 명령:

```sh
./gradlew ktlintCheck
./gradlew test
./gradlew check
./gradlew buildPlugin
./gradlew verifyPlugin
```

기여 규칙과 fixture 작성 기준은 [`CONTRIBUTING.md`](CONTRIBUTING.md)를 참고하세요.

## 문제 확인

warning이 뜨지 않는다면 다음을 확인하세요.

1. rule이 initializer가 rule call chain인 `@ArchTest static final ArchRule` field인지 확인합니다. 다른 선언 형태이면 Rule Overview가 그 형태를 알려 줍니다.
2. `@AnalyzeClasses(packages = ...)`가 있다면 현재 Java 파일 package가 scope 안인지 확인합니다.
3. [support matrix](docs/rule-support-matrix.md)에서 rule 형태를 확인합니다.
4. rule field의 gutter 아이콘을 확인하거나([Rule 파일의 rule 상태](#rule-파일의-rule-상태) 참고), **ArchUnit Lens** tool window에서 unsupported metadata, scan metrics, 스캔 제외 설정이나 source root 밖에 있어서 건너뛴 후보를 확인합니다([설정](#설정) 참고). rule은 프로젝트 index로 찾으므로 rule 파일을 열어 둘 필요가 없습니다. 발견된 rule이 없으면 overview에서 ArchUnit 라이브러리 누락, 스캔 중 건너뛴 후보, `ArchTest`를 언급하지만 표시할 수 있는 `@ArchTest` member가 없는 파일(예: annotation이 ArchUnit의 것으로 resolve되지 않는 경우) 등 가능한 원인을 확인할 수 있습니다. **현재 파일만**을 켠 상태에서 "이 파일에 적용되는 rule이 없습니다(전체 {0}개)."가 보이면(`{0}`은 프로젝트의 rule 수) rule은 있지만 파일의 package가 범위에 들고 파일이 그 module classpath에 있는 test class가 실행하는 rule은 없다는 뜻입니다.
5. **ArchUnit Lens** tool window에서 **진단**을 선택하면 마지막 rule 스캔의 스캔 진단(index에서 찾은 후보 파일 수와 건너뛰거나 무시한 후보 파일 수, rule 수, 스캔 시간, package cache metrics)을 확인할 수 있습니다. rule을 스캔할 때마다 IDE log에도 한 줄씩 기록하려면 **Help | Diagnostic Tools | Debug Log Settings**에 `#io.github.archunitlens.rules.ArchRuleProjectService`를 추가한 뒤 `idea.log`(Windows에서는 **Help | Show Log in Explorer**, macOS에서는 **Help | Show Log in Finder**, Linux에서는 **Help | Show Log in Files**로 폴더를 열 수 있음)에서 `ArchUnit Lens scan completed`를 검색합니다. 이 줄은 debug 수준으로 기록하므로 해당 category를 켜지 않으면 log에 남지 않습니다.
