# vendor 的 Egloo 源码全部是 Kotlin 公开 API，R8 会按调用点内联/裁剪；
# 没有反射入口，不需要额外的 keep 规则。
