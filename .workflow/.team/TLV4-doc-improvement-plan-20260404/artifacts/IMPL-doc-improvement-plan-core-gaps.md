## Summary

Implemented the doc-validated core gaps in the current codebase:

- `VoucherOrderController.seckillVoucher()` now invokes the service exactly once.
- `BlogController.saveBlog()` now delegates to `blogService.saveBlog(blog)`.
- `BlogCommentsController` now exposes minimal comment creation and paged query endpoints backed by the service layer.
- `ShopTypeServiceImpl.queryshopTypeList()` now handles `null` Redis list results safely and treats `null`/empty DB results as failure.

## Files Modified

- `src/main/java/com/hmdp/controller/VoucherOrderController.java`
- `src/main/java/com/hmdp/controller/BlogController.java`
- `src/main/java/com/hmdp/controller/BlogCommentsController.java`
- `src/main/java/com/hmdp/service/IBlogCommentsService.java`
- `src/main/java/com/hmdp/service/impl/BlogCommentsServiceImpl.java`
- `src/main/java/com/hmdp/service/impl/ShopTypeServiceImpl.java`
- `src/test/java/com/hmdp/controller/ControllerDelegationTest.java`
- `src/test/java/com/hmdp/service/impl/BlogCommentsServiceImplTest.java`
- `src/test/java/com/hmdp/service/impl/ShopTypeServiceImplTest.java`

## Validation

Attempted:

```bash
mvn -Dmaven.repo.local=/tmp/m2 -Dtest=ControllerDelegationTest,BlogCommentsServiceImplTest,ShopTypeServiceImplTest test
```

Result:

- Build did not reach code compilation or test execution completion.
- Dependency resolution failed on remote artifact handshakes for:
  - `ch.qos.logback:logback-classic:1.2.11`
  - `ch.qos.logback:logback-core:1.2.11`
  - `org.springframework.data:spring-data-keyvalue:2.7.5`

No code-level compilation or test failures were surfaced before the remote dependency failure.
