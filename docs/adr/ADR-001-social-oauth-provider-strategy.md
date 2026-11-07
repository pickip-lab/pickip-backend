# ADR-001: 소셜 로그인 제공자별 차이를 인증 핵심 로직에서 격리한다

## Status

Accepted

## Date

2026-11-07

## Context

PICKIP은 현재 Kakao Login을 지원하며 추후 Naver 등 다른 소셜 로그인 제공자를 추가할 계획이다.

소셜 로그인 제공자는 모두 OAuth 기반이라는 공통점이 있지만 다음 세부 사항은 서로 다르다.

- Authorization 및 Token endpoint
- Client 인증 방식과 요청 파라미터
- 사용자 정보 endpoint와 응답 구조
- 이메일, 닉네임, 프로필 이미지 제공 여부
- 사용자 동의 및 Scope 정책
- 오류 응답 형식과 장애 처리 방식

이 차이를 `AuthService`에서 직접 처리하면 제공자가 추가될 때마다 조건문과 외부 API DTO가 인증 핵심 로직에 누적된다. 그러면 OAuth 제공자 연동 변경이 PICKIP 사용자 생성, PKCE 검증, 토큰 발급과 같은 내부 인증 흐름에 영향을 준다.

반대로 모든 제공자의 절차를 하나의 공통 추상화에 과도하게 맞추면 제공자별 차이가 Boolean 옵션이나 빈 메서드로 다시 노출될 수 있다. 따라서 무엇을 공통 흐름으로 유지하고 무엇을 제공자별 구현으로 격리할지 결정해야 한다.

## Decision Drivers

- 새로운 제공자를 추가할 때 기존 인증 핵심 로직의 변경을 최소화해야 한다.
- 제공자 Access Token과 응답 DTO가 내부 인증 계층으로 노출되지 않아야 한다.
- 제공자별 요청, 응답 변환 및 오류 처리를 독립적으로 테스트할 수 있어야 한다.
- 공통 인터페이스가 제공자별 특수 기능까지 억지로 일반화하지 않아야 한다.
- 초기 서비스 규모에 맞게 외부 Identity Broker 도입 없이 애플리케이션 내부에서 관리할 수 있어야 한다.

## Alternatives Considered

### 1. `AuthService` 내부의 `if` 또는 `switch`로 분기

```java
if (provider == KAKAO) {
    // Kakao OAuth 처리
} else if (provider == NAVER) {
    // Naver OAuth 처리
}
```

장점:

- 초기 구현이 단순하고 클래스 수가 적다.
- 제공자가 하나뿐인 단계에서는 흐름을 한 파일에서 확인할 수 있다.

단점:

- 제공자가 추가될 때마다 `AuthService`를 수정해야 한다.
- 외부 API 통신과 PICKIP 인증 정책의 변경 이유가 하나의 클래스에 섞인다.
- 제공자별 DTO와 오류 처리가 핵심 인증 로직으로 전파된다.
- 조건 분기가 늘어날수록 테스트해야 할 조합이 증가한다.

### 2. 하나의 서비스에 제공자별 메서드를 추가

```java
loginWithKakao(code);
loginWithNaver(code);
```

장점:

- 제공자별 메서드가 명시적이어서 조건문보다 읽기 쉽다.
- 작은 규모에서는 빠르게 구현할 수 있다.

단점:

- 하나의 서비스가 모든 제공자의 설정, DTO 및 오류를 알아야 한다.
- 제공자가 추가될수록 서비스의 책임과 변경 이유가 늘어난다.
- 공통 인증 흐름을 제공자별 메서드에서 중복 구현할 가능성이 있다.

### 3. 추상 클래스와 Template Method 사용

토큰 교환, 사용자 정보 조회, 내부 프로필 변환 순서를 추상 클래스에서 고정하고 제공자 구현이 각 단계를 재정의하는 방식이다.

장점:

- 공통 알고리즘의 실행 순서를 강제할 수 있다.
- 제공자 구현 사이의 중복 코드를 상위 클래스에서 재사용할 수 있다.

단점:

- 모든 제공자가 동일한 절차를 따른다는 가정이 필요하다.
- OAuth와 OIDC, 추가 인증 단계처럼 흐름이 달라지면 상위 클래스에 조건이 누적된다.
- 상속을 통해 구현이 결합되며 제공자별 특수 기능 때문에 빈 Hook이나 옵션이 늘어날 수 있다.

### 4. Spring Security OAuth2 Client에 제공자 설정 위임

표준 OAuth 클라이언트 기능을 프레임워크에 위임하는 방식이다.

장점:

- Authorization Code 교환과 OAuth 보안 처리를 검증된 프레임워크에 맡길 수 있다.
- 표준 제공자는 설정 중심으로 추가할 수 있다.

단점:

- PICKIP의 모바일 PKCE 교환 코드 흐름과 사용자 생성 절차를 별도로 연결해야 한다.
- 제공자별 사용자 응답 정규화와 오류 변환은 여전히 필요하다.
- 현재 한 개 제공자를 지원하는 단계에서는 프레임워크의 로그인 세션 및 필터 흐름이 필요한 범위보다 클 수 있다.

### 5. Strategy + Registry + Provider Adapter 사용

공통 계약을 구현하는 제공자별 클라이언트를 만들고, Registry가 런타임에 적절한 구현을 선택하는 방식이다.

장점:

- 인증 핵심 서비스가 특정 제공자의 API 형식을 알지 않아도 된다.
- 제공자별 통신과 변환을 독립적으로 구현하고 테스트할 수 있다.
- 새로운 제공자를 기존 흐름에 연결하기 쉽다.

단점:

- 제공자마다 구현체, 설정 및 DTO 파일이 필요하다.
- 공통 인터페이스가 잘못 설계되면 최소 공통 분모만 남거나 추상화가 누수될 수 있다.
- 구현체 등록과 선택 규칙을 별도로 관리해야 한다.

## Decision

소셜 로그인 제공자별 OAuth 통신을 `SocialOAuthClient` 구현체로 격리하고, `SocialOAuthClientRegistry`가 `SocialProvider`에 해당하는 구현체를 선택하도록 한다.

이 구조는 런타임에 제공자별 동작을 선택한다는 점에서 Strategy Pattern을 사용한다. 동시에 외부 제공자의 프로토콜과 응답을 PICKIP의 `SocialProfile`로 변환한다는 점에서 각 구현체는 외부 연동 Adapter 역할도 한다.

패턴 자체가 결정의 목적은 아니다. 핵심 결정은 외부 제공자에 대한 지식을 인증 핵심 로직 밖으로 밀어내고, 내부 인증 흐름이 안정적인 공통 계약에만 의존하도록 만드는 것이다.

### Provider 영역의 책임

각 `SocialOAuthClient` 구현체는 다음을 담당한다.

- 제공자 Authorization URI 생성
- Authorization Code를 제공자 Access Token으로 교환
- 제공자 사용자 정보 조회
- 제공자 응답을 공통 `SocialProfile`로 변환
- 제공자 통신 오류를 PICKIP API 오류로 변환

제공자 Access Token은 구현체 내부에서만 사용하고 `AuthService`나 모바일 앱에 노출하지 않는다.

### 인증 핵심 영역의 책임

`AuthService`는 제공자와 무관한 다음 흐름을 담당한다.

- 허용된 앱 Redirect URI 검증
- OAuth state 및 로그인 시도 관리
- PKCE 검증과 일회용 교환 코드 소비
- 소셜 계정으로 PICKIP 사용자 조회 또는 생성
- PICKIP Access Token과 Refresh Token 발급
- Refresh Token 회전과 폐기

### 공통 계약

```java
public interface SocialOAuthClient {
    SocialProvider provider();

    URI buildAuthorizationUri(String state);

    SocialProfile fetchProfile(String authorizationCode);
}
```

현재 `KakaoOAuthClient`가 이 계약을 구현한다. Naver를 추가할 때는 `NaverOAuthClient`와 제공자별 설정 및 응답 DTO를 추가해 같은 Registry에 등록한다.

## Consequences

### Positive

- `AuthService`는 Kakao 또는 Naver의 endpoint와 응답 구조를 알지 않는다.
- 제공자 변경으로 인한 영향이 해당 Adapter 패키지에 집중된다.
- 제공자별 단위 테스트와 장애 시나리오 테스트가 가능하다.
- 제공자 Access Token의 노출 범위가 줄어든다.
- 새로운 제공자 추가 시 PKCE, 사용자 생성, PICKIP 토큰 발급 흐름을 재사용할 수 있다.

### Negative

- 제공자마다 설정, 구현체 및 응답 DTO가 추가되어 파일 수가 증가한다.
- `SocialProfile`에 모든 제공자의 특수 정보를 담을 수 없으므로 제공자 고유 기능이 필요해지면 별도의 계약이 필요하다.
- 제공자를 추가할 때 구현체만 추가하면 끝나는 것은 아니다. `SocialProvider`, 환경 설정, DB provider 제약조건 및 통합 테스트도 함께 변경해야 한다.
- Registry에 동일한 Provider 구현체가 두 개 등록되면 어떤 구현을 선택할지 모호해질 수 있다.

## Follow-up Actions

- `SocialOAuthClientRegistry`가 동일한 Provider 구현체의 중복 등록을 발견하면 애플리케이션 시작 단계에서 실패하도록 검증한다.
- Naver 구현 시 `AuthService` 변경 없이 제공자 구현체가 연결되는지 통합 테스트로 확인한다.
- 제공자별 오류 코드와 관측 지표에 Provider 정보를 포함할지 결정한다.
- Provider 특수 기능이 필요해질 때 기존 인터페이스에 옵션을 누적하지 않고 별도 인터페이스 또는 서비스로 분리한다.

## Revisit When

다음 조건 중 하나가 발생하면 이 결정을 재검토한다.

- 지원하는 제공자가 많아져 직접 관리 비용이 커진다.
- OAuth뿐 아니라 OIDC Discovery, nonce 검증 등 표준 기능이 필요해진다.
- 소셜 로그인 외에 Provider API를 지속적으로 호출해야 한다.
- Auth0, Cognito, Keycloak 같은 외부 Identity Broker 도입이 운영상 유리해진다.
- 제공자별 흐름 차이로 인해 `SocialOAuthClient` 계약을 지키기 위해 다수의 옵션이나 빈 구현이 필요해진다.

## Related Documents

- [인증 설정 및 API 사용 방법](../authentication/README.md)
- [`SocialOAuthClient`](../../src/main/java/com/pickip/auth/oauth/SocialOAuthClient.java)
- [`SocialOAuthClientRegistry`](../../src/main/java/com/pickip/auth/oauth/SocialOAuthClientRegistry.java)
- [`KakaoOAuthClient`](../../src/main/java/com/pickip/auth/oauth/kakao/KakaoOAuthClient.java)
- [`AuthService`](../../src/main/java/com/pickip/auth/service/AuthService.java)
