package com.github.tvbox.osc.mobile.ui.home.rfw

/**
 * 求值后的元素：type 是构造名，args 里的子节点还是 RfwElement。
 *
 * 取值严格对齐 rfw 的 `DataSource.v<T>()`：Dart 里 `3 is double` 为 false，
 * 所以主题里写 `width: 38`（整数）在 PeekPro 上是被忽略的。这里同样只认
 * Double 当小数、只认 Long/Int 当整数，避免两边渲染出不同尺寸。
 *
 * 用 data class 做结构相等，Compose 能跳过数据没变的子树。
 */
data class RfwElement(
    val type: String,
    val args: Map<String, Any?>,
    /** 源码行号（宿主组件调用处），预览检查模式点元素定位源码用 */
    val line: Int = 0,
) {
    fun child(key: String = "child"): RfwElement? = args[key] as? RfwElement

    fun children(key: String = "children"): List<RfwElement> =
        (args[key] as? List<*>)?.filterIsInstance<RfwElement>().orEmpty()

    fun has(key: String): Boolean = args[key] != null

    fun string(key: String): String? = args[key] as? String

    /** 对齐 v<double>：只有小数字面量/宿主给的 Double 才算 */
    fun double(key: String): Double? = RfwValues.strictDouble(args[key])

    /** 对齐 v<int> */
    fun int(key: String): Int? = RfwValues.strictLong(args[key])?.toInt()

    fun long(key: String): Long? = RfwValues.strictLong(args[key])

    fun bool(key: String): Boolean? = args[key] as? Boolean

    fun map(key: String): Map<*, *>? = args[key] as? Map<*, *>

    fun list(key: String): List<*>? = args[key] as? List<*>

    fun event(key: String): RfwEvent? = args[key] as? RfwEvent

    override fun toString(): String = "$type(${args.keys.joinToString(",")})"
}

/** 事件回调：名字 + 求值后的参数 */
data class RfwEvent(val name: String, val arguments: Map<String, Any?>)

/** `(x) => ...` 模板参数，保留捕获的作用域 */
class RfwBuilderArg(val declaration: RfwWidgetBuilderDeclaration, val scope: RfwScope)

/** 求值作用域：整棵数据、当前 widget 参数、循环变量栈、模板参数 */
class RfwScope(
    val data: Any? = null,
    val arguments: Any? = null,
    val loopValues: List<Any?> = emptyList(),
    val builderArguments: Map<String, Any?> = emptyMap(),
) {
    fun pushLoop(value: Any?): RfwScope = copy(loopValues = loopValues + value)

    fun copy(
        data: Any? = this.data,
        arguments: Any? = this.arguments,
        loopValues: List<Any?> = this.loopValues,
        builderArguments: Map<String, Any?> = this.builderArguments,
    ): RfwScope = RfwScope(data, arguments, loopValues, builderArguments)
}

/**
 * RFW 求值器：把 AST + 数据求值成一棵 RfwElement 树。
 * 主题里声明的组件就地展开；其余名字原样产出元素节点，交给渲染层按 PeekPro 的
 * core.widgets / peek.home 组件表处理（不认识的名字渲染成红色占位条）。
 */
class RfwRuntime(
    libraries: List<RfwLibrary>,
    @Suppress("UNUSED_PARAMETER") localWidgets: Set<String> = emptySet(),
) {
    private val remoteWidgets = HashMap<String, RfwWidgetDeclaration>()

    init {
        libraries.forEach { library ->
            library.declarations.forEach { declaration ->
                remoteWidgets[declaration.name] = declaration
            }
        }
    }

    val declaredWidgets: Set<String> get() = remoteWidgets.keys

    /** 入口：渲染某个 widget */
    fun render(
        widgetName: String = RfwLibrary.ROOT,
        data: Any?,
        arguments: Map<String, Any?> = emptyMap(),
    ): RfwElement? {
        val declaration = remoteWidgets[widgetName]
            ?: throw RfwParseException("主题里没有组件 $widgetName", RfwLocation(1, 1))
        val scope = RfwScope(data = data, arguments = arguments)
        return instantiate(declaration, arguments, scope, depth = 0)
    }

    // ------------------------------------------------------------ 实例化

    private fun instantiate(
        declaration: RfwWidgetDeclaration,
        arguments: Map<String, Any?>,
        parent: RfwScope,
        depth: Int,
    ): RfwElement? {
        if (depth > MAX_DEPTH) {
            throw RfwParseException("组件嵌套超过 $MAX_DEPTH 层，可能是组件互相引用", RfwLocation(1, 1))
        }
        val scope = parent.copy(arguments = arguments, loopValues = emptyList())
        return when (val root = declaration.root) {
            is RfwConstructorCall -> evalCall(root, scope, depth)
            is RfwSwitch -> evalSwitch(root, scope, depth) as? RfwElement
            else -> null
        }
    }

    private fun evalCall(call: RfwConstructorCall, scope: RfwScope, depth: Int): RfwElement? {
        val evaluated = LinkedHashMap<String, Any?>(call.arguments.size)
        call.arguments.forEach { (key, value) -> evaluated[key] = eval(value, scope, depth) }
        val remote = remoteWidgets[call.name]
        if (remote != null) return instantiate(remote, evaluated, scope, depth + 1)
        return RfwElement(call.name, evaluated, call.location?.line ?: 0)
    }

    // ------------------------------------------------------------ 求值

    private fun eval(value: Any?, scope: RfwScope, depth: Int): Any? = when (value) {
        null -> null
        is RfwConstructorCall -> evalCall(value, scope, depth)
        is RfwSwitch -> evalSwitch(value, scope, depth)
        is RfwDataReference -> resolvePath(scope.data, value.parts)
        is RfwArgsReference -> resolvePath(scope.arguments, value.parts)
        is RfwStateReference -> null
        is RfwLoopReference -> {
            val index = scope.loopValues.size - 1 - value.depth
            if (index < 0) null else resolvePath(scope.loopValues[index], value.parts)
        }
        is RfwEventHandler -> RfwEvent(
            value.name,
            value.arguments.mapValues { (_, argument) -> eval(argument, scope, depth) },
        )
        is RfwWidgetBuilderArgReference -> {
            val captured = scope.builderArguments[value.name] as? RfwBuilderArg
            if (captured == null) null else eval(captured.declaration.child, captured.scope, depth)
        }
        is RfwWidgetBuilderDeclaration -> RfwBuilderArg(value, scope)
        is RfwSetState -> null
        is List<*> -> evalList(value, scope, depth)
        is Map<*, *> -> {
            val out = LinkedHashMap<String, Any?>(value.size)
            value.forEach { (key, item) -> out[key.toString()] = eval(item, scope, depth) }
            out
        }
        else -> value
    }

    private fun evalSwitch(node: RfwSwitch, scope: RfwScope, depth: Int): Any? {
        val subject = eval(node.value, scope, depth)
        val branch = node.branch(subject) ?: return null
        return eval(branch, scope, depth)
    }

    private fun evalList(list: List<*>, scope: RfwScope, depth: Int): List<Any?> {
        val out = ArrayList<Any?>(list.size)
        list.forEach { item ->
            if (item is RfwLoop) {
                val collection = eval(item.collection, scope, depth)
                iterableOf(collection).forEach { element ->
                    val value = eval(item.template, scope.pushLoop(element), depth)
                    if (value != null) out.add(value)
                }
            } else {
                val value = eval(item, scope, depth)
                if (value != null) out.add(value)
            }
        }
        return out
    }

    private fun iterableOf(value: Any?): List<Any?> = when (value) {
        is List<*> -> value
        else -> emptyList()
    }

    private fun resolvePath(root: Any?, parts: List<String>): Any? {
        var current: Any? = root
        parts.forEach { part ->
            current = when (val node = current) {
                is Map<*, *> -> node[part]
                is List<*> -> part.toIntOrNull()?.let { node.getOrNull(it) }
                else -> null
            }
            if (current == null) return null
        }
        return current
    }

    private companion object {
        const val MAX_DEPTH = 64
    }
}
