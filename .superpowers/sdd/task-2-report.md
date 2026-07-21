# Task 2 Report

## changed files

- `backend/src/main/java/com/fitnesscoach/user/Role.java`
- `backend/src/main/java/com/fitnesscoach/user/User.java`
- `backend/src/main/java/com/fitnesscoach/auth/AuthService.java`
- `backend/src/main/java/com/fitnesscoach/security/JwtService.java`
- `backend/src/main/java/com/fitnesscoach/config/SecurityConfig.java`
- `backend/src/main/resources/db/migration/V9__add_role_to_users.sql`
- `backend/src/test/java/com/fitnesscoach/auth/AuthServiceTest.java`
- `backend/src/test/java/com/fitnesscoach/security/AdminAuthorizationTest.java`
- `backend/src/test/java/com/fitnesscoach/security/JwtServiceTest.java`

## tests executed with exact commands/results

- `.\mvnw.cmd "-Dtest=AuthServiceTest,JwtServiceTest,AdminAuthorizationTest" test`
  - First attempt failed at test compile because `Role` did not exist yet.
  - Second attempt failed because the first integration-test setup tried to connect to the real PostgreSQL datasource.
  - Third attempt failed because Flyway migrations use PostgreSQL types unsupported by the temporary H2 setup.
  - Final attempt passed after converting the authorization check to a MVC security slice.
- Final result:
  - `Tests run: 6, Failures: 0, Errors: 0, Skipped: 0`
  - `BUILD SUCCESS`

## spec verdict

- Added persisted `USER` / `ADMIN` role model with default `USER`: yes
- Preserved existing users through migration default: yes (`V9__add_role_to_users.sql`)
- Included role in JWT claims: yes (`role`)
- Mapped role to Spring Security authorities: yes (`ROLE_USER` / `ROLE_ADMIN`)
- Protected `/api/v1/admin/**` with admin-only authorization: yes
- Tested anonymous `401`, user `403`, admin `200`: yes

## concerns

- I ran the focused backend security tests required by the task. I did not run separate web or RAG checks because this change is backend-only and the task contract explicitly asked for focused security coverage.
- Maven still emits an existing warning about the missing explicit `jacoco-maven-plugin` version in `backend/pom.xml`; this change does not introduce that warning.

## follow-up fix notes for review findings

- Replaced the prior mock-user MVC authorization test with a real Spring Boot security integration that persists `USER` and `ADMIN` records, issues real JWTs through `JwtService`, and exercises the request path through `JwtAuthFilter` → `UserDetailsServiceImpl` → `User#getAuthorities()`.
- Updated the security exception handlers so forbidden admin access now returns the repository's homogeneous JSON error payload shape with `timestamp`, `status`, `error`, `message`, and `path`.

## follow-up test evidence

- RED: `.\mvnw.cmd "-Dtest=AdminAuthorizationTest" test`
  - Failed as expected before the fix because the `403` response body was empty and did not satisfy `$.timestamp`.
- GREEN: `.\mvnw.cmd "-Dtest=AdminAuthorizationTest" test`
  - Final result: `Tests run: 3, Failures: 0, Errors: 0, Skipped: 0`
  - Build result: `BUILD SUCCESS`
