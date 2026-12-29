# 프로젝트 조회 캐시 운영 (ADR-0013)

프로젝트 목록·상세는 Redis에 10분 동안 보관할 수 있다. 수정 API가 없어서 **앱은 DB가 바뀐 것을 모른다.**
DB를 직접 고치거나 초기 데이터를 다시 넣었다면 아래 절차로 캐시를 지운다. 지우지 않으면 최대 10분 동안 옛 내용이 보인다.

## 켜고 끄기

| 환경변수 | 기본값 | 뜻 |
| --- | --- | --- |
| `PROJECT_CACHE_ENABLED` | `false` | `true`면 Redis에 보관한다. Redis가 없거나 고장이어도 DB로 읽으므로 조회는 계속 된다 |
| `PROJECT_CACHE_TTL` | `10m` | 보관 시간. 지우는 것을 잊었을 때의 보험이다 |
| `CACHE_KEY_PREFIX` | `likelion14:local` | **켜기 전에 반드시 환경별로 정한다**(예: `likelion14:prod`). 키가 다른 환경과 섞이지 않게 한다 |

끄려면 `PROJECT_CACHE_ENABLED=false`로 두고 재시작한다. 시작 로그의 `Project cache enabled=... key=...`로 확인한다.

## 키

```
{CACHE_KEY_PREFIX}:project:v1:list           목록
{CACHE_KEY_PREFIX}:project:v1:detail:{id}    상세
```

값은 JSON이다. 이미지는 완성된 URL이 아니라 `objectKey`만 들어 있다. 그래서 `PROJECT_IMAGE_BASE_URL`을 바꿀 때는 캐시를 지우지 않아도 된다.

## DB를 고친 뒤 지우기

Redis에 접속할 수 있는 곳에서 실행한다. 비밀번호는 명령줄에 쓰지 않고 `REDISCLI_AUTH` 환경변수로 넘긴다.

프로젝트 하나(예: 3번)를 고쳤다면 목록과 그 상세를 지운다. 목록에도 이름·요약·대표 이미지가 들어 있기 때문이다.

```bash
redis-cli DEL likelion14:prod:project:v1:list likelion14:prod:project:v1:detail:3
```

초기 데이터를 다시 넣었거나 무엇이 바뀌었는지 모르면 프로젝트 키를 모두 지운다. `KEYS`는 Redis를 멈추게 할 수 있으니 `SCAN`으로 찾는다.

```bash
redis-cli --scan --pattern 'likelion14:prod:project:*' | xargs -r redis-cli UNLINK
```

지운 뒤 첫 요청이 DB에서 읽어 다시 채운다.

## 주의

- 인증 캐시(`auth:v1:*`)는 지우지 않는다. 패턴을 `project:*`로 좁힌다
- 저장 값의 형식을 바꾸는 코드 변경이면 키 버전을 `v2`로 올린다. 운영 중 DB 수정에는 버전을 올리지 않는다(재배포가 필요하다)
