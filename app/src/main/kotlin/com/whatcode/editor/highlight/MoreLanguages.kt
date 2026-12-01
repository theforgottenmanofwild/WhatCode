package com.whatcode.editor.highlight

import com.whatcode.editor.Family
import com.whatcode.editor.Lang

/** Further languages, in a file of their own: each with the file extensions that pick it. */
internal object MoreLanguages {
    /** A comment or string from [open] to [close] that may run over several lines. Both are regular expressions. */
    private fun span(open: String, close: String, color: Int): Pair<String, Int> = "$open[\\s\\S]*?(?:$close|\\z)" to color

    private val luaLong: List<Pair<String, Int>> =
        (0..3).map { "=".repeat(it) }.flatMap {
            listOf(span("--\\[$it\\[", "\\]$it\\]", COMMENT), span("\\[$it\\[", "\\]$it\\]", STRING))
        }

    private val LUA_KW = words("and function in local not or self")
    private val LUA_CTRL = words("break do else elseif end for goto if repeat return then until while")

    private val LUA = Lang(
        "Lua", keywords = LUA_KW, controls = LUA_CTRL, constants = words("true false nil"),
        defWords = words("function"), lineComments = listOf("--"), early = luaLong,
    )
    private val LUAU = Lang(
        "Luau", keywords = LUA_KW + words("export type typeof"), controls = LUA_CTRL + words("continue"),
        constants = words("true false nil"), types = words("string number boolean any unknown never thread buffer"),
        defWords = words("function"), typeWords = words("type"), lineComments = listOf("--"), quotes = "\"'`",
        capitalizedTypes = true, early = luaLong,
    )
    private val ZIG = Lang(
        "Zig",
        keywords = words("addrspace align allowzero and anyframe anytype asm async await callconv comptime const enum error export extern fn inline linksection noalias noinline nosuspend opaque or packed pub struct suspend test threadlocal union unreachable usingnamespace var volatile"),
        controls = words("break catch continue defer else errdefer for if orelse resume return switch try while"),
        constants = words("true false null undefined"),
        types = words("i8 i16 i32 i64 i128 isize u8 u16 u32 u64 u128 usize f16 f32 f64 f128 bool void noreturn type anyerror comptime_int comptime_float"),
        defWords = words("fn"), lineComments = listOf("//"), capitalizedTypes = true,
        extras = listOf("""@[A-Za-z_]\w*""" to FUNCTION),
    )
    private val R_LANG = Lang(
        "R", keywords = words("function in library require"),
        controls = words("break else for if next repeat return switch while"),
        constants = words("TRUE FALSE NULL NA Inf NaN"), lineComments = listOf("#"), quotes = "\"'`",
    )
    private val JULIA = Lang(
        "Julia",
        keywords = words("abstract baremodule const export function global import let local macro module mutable primitive quote struct type using where"),
        controls = words("begin break catch continue do else elseif end finally for if return try while"),
        constants = words("true false nothing missing"), defWords = words("function macro"), typeWords = words("struct type"),
        lineComments = listOf("#"), quotes = "\"", tripleQuotes = true, capitalizedTypes = true,
        early = listOf(span("#=", "=#", COMMENT)),
        extras = listOf("""'(?:\\.|[^'\\\n])'""" to STRING, """@[A-Za-z_]\w*""" to FUNCTION),
    )
    private val HASKELL = Lang(
        "Haskell",
        keywords = words("class data deriving family forall foreign import infix infixl infixr instance module newtype qualified type where as hiding let in"),
        controls = words("case do else if mdo of then"), typeWords = words("class data newtype type instance"),
        lineComments = listOf("--"), quotes = "\"", capitalizedTypes = true, calls = false,
        early = listOf(span("\\{-", "-\\}", COMMENT)),
        extras = listOf("""(?<![\w'])'(?:\\[^'\n]+|[^'\\\n])'""" to STRING),
    )
    private val ELM = Lang(
        "Elm", keywords = words("alias as exposing import infix module port type let in"),
        controls = words("case else if of then"), typeWords = words("type alias"),
        lineComments = listOf("--"), tripleQuotes = true, capitalizedTypes = true, calls = false,
        early = listOf(span("\\{-", "-\\}", COMMENT)),
    )
    private val ELIXIR = Lang(
        "Elixir",
        keywords = words("alias and def defp defmodule defmacro defmacrop defstruct defprotocol defimpl defguard fn import in not or quote require unquote use when"),
        controls = words("after case catch cond do else end for if raise receive rescue try unless with"),
        constants = words("true false nil"), defWords = words("def defp defmacro defmacrop"), typeWords = words("defmodule defprotocol defimpl"),
        lineComments = listOf("#"), tripleQuotes = true, capitalizedTypes = true,
        extras = listOf("""(?<![:\w]):[A-Za-z_]\w*[?!]?""" to CONSTANT, """@[a-z_]\w*""" to PROPERTY),
    )
    private val ERLANG = Lang(
        "Erlang",
        keywords = words("and andalso band bnot bor bsl bsr bxor div fun not or orelse rem xor when"),
        controls = words("after begin case catch cond end if maybe of receive throw try else"),
        constants = words("true false undefined ok error"), lineComments = listOf("%"), quotes = "\"'",
        extras = listOf("""(?m:^-[a-z_]+)""" to CONTROL, """\b[A-Z_]\w*""" to PROPERTY),
    )
    private val CLOJURE = Lang(
        "Clojure", keywords = words("def defn defmacro defrecord defprotocol deftype fn let ns require import quote var"),
        controls = words("case cond do for if loop recur throw try catch finally when"),
        constants = words("true false nil"), lineComments = listOf(";"), quotes = "\"", calls = false,
        extras = listOf("""(?<![\w:]):[\w./?!*+<>=-]+""" to CONSTANT),
    )
    private val LISP = Lang(
        "Lisp", keywords = words("defun defmacro defvar defparameter defconstant defclass defmethod defgeneric lambda let setf setq quote define"),
        controls = words("case cond do dolist dotimes if loop progn unless when return"),
        constants = words("t nil"), lineComments = listOf(";"), quotes = "\"", calls = false, caseInsensitive = true,
        early = listOf(span("#\\|", "\\|#", COMMENT)),
    )
    private val PERL = Lang(
        "Perl", keywords = words("my our local sub use no package require BEGIN END print say bless"),
        controls = words("die do else elsif for foreach if last next redo return unless until while"),
        defWords = words("sub"), typeWords = words("package"), lineComments = listOf("#"), quotes = "\"'`",
        early = listOf("""[$]#""" to PROPERTY, span("(?m:^=(?:pod|head\\d|over|item|begin|for)\\b)", "(?m:^=cut[^\\n]*)", COMMENT)),
        extras = listOf("""[$@%](?:\{\w+\}|[A-Za-z_]\w*)""" to PROPERTY),
    )
    private val POWERSHELL = Lang(
        "PowerShell", keywords = words("class enum filter function param using begin process end"),
        controls = words("break catch continue do else elseif exit finally for foreach if return switch throw trap try until while"),
        defWords = words("function filter"), typeWords = words("class enum"), lineComments = listOf("#"),
        caseInsensitive = true, calls = false, early = listOf(span("<#", "#>", COMMENT)),
        extras = listOf("""[$](?:\{[^}\n]*\}|[A-Za-z_][\w:]*)""" to PROPERTY, """\b[A-Za-z]+-[A-Za-z]+\b""" to FUNCTION),
    )
    private val BATCH = Lang(
        "Batch", keywords = words("call echo set setlocal endlocal shift start title cd pushd popd"),
        controls = words("if else for in do goto exit not exist defined"), lineComments = listOf("::"), quotes = "\"",
        caseInsensitive = true, calls = false,
        early = listOf("""(?mi:^[ \t]*@?rem\b[^\n]*)""" to COMMENT),
        extras = listOf("""%%?~?[\w]+%?""" to PROPERTY, """(?m:^[ \t]*:\w+)""" to FUNCTION),
    )
    private val OBJC = Lang(
        "Objective-C",
        keywords = words("auto const enum extern inline register restrict sizeof static struct typedef union volatile void char short int long float double signed unsigned id self super instancetype"),
        controls = words("break case continue default do else for goto if return switch while"),
        constants = words("true false NULL nil YES NO"), typeWords = words("struct enum union"),
        lineComments = listOf("//"), blockComments = true, capitalizedTypes = true,
        extras = listOf("""(?m:^[ \t]*#[ \t]*[A-Za-z]+)""" to CONTROL, """@[A-Za-z_]\w*""" to KEYWORD),
    )
    private val GROOVY = Lang(
        "Groovy",
        keywords = words("abstract as class def enum extends final implements import in instanceof interface new package private protected public static super this trait var void"),
        controls = words("break case catch continue default do else finally for if return switch throw try while"),
        constants = words("true false null"), defWords = words("def"), typeWords = words("class interface trait enum"),
        lineComments = listOf("//"), blockComments = true, tripleQuotes = true, capitalizedTypes = true,
    )
    private val NIM = Lang(
        "Nim",
        keywords = words("and as bind concept const converter distinct enum export from func import include iterator let macro method mixin not object of or proc ptr ref static template tuple type using var"),
        controls = words("block break case continue defer discard elif else end except finally for if raise return try when while yield"),
        constants = words("true false nil"), defWords = words("proc func method iterator template macro"),
        lineComments = listOf("#"), quotes = "\"", tripleQuotes = true, capitalizedTypes = true,
        early = listOf(span("#\\[", "\\]#", COMMENT)),
        extras = listOf("""'(?:\\.[^'\n]*|[^'\\\n])'""" to STRING),
    )
    private val OCAML = Lang(
        "OCaml",
        keywords = words("and as class constraint exception external fun function functor in include inherit let method module mutable new nonrec object of open private rec sig struct type val virtual with"),
        controls = words("begin do done downto else end for if match then to try when while"),
        constants = words("true false"), typeWords = words("type"), quotes = "\"", capitalizedTypes = true, calls = false,
        block = "(*" to "*)", early = listOf(span("\\(\\*", "\\*\\)", COMMENT)),
        extras = listOf("""(?<![\w'])'(?:\\[^'\n]+|[^'\\\n])'""" to STRING),
    )
    private val FSHARP = Lang(
        "F#",
        keywords = words("abstract and as base class default delegate exception extern fun function global in inherit inline interface internal let member module mutable namespace new of open override private public rec static struct type use val void with async task"),
        controls = words("begin do done downto elif else end finally for if match return then to try when while yield"),
        constants = words("true false null"), typeWords = words("type"), lineComments = listOf("//"),
        quotes = "\"", tripleQuotes = true, capitalizedTypes = true, early = listOf(span("\\(\\*(?!\\))", "\\*\\)", COMMENT)),
    )
    private val PASCAL = Lang(
        "Pascal",
        keywords = words("and array as class const constructor destructor div function implementation in inherited interface is mod not object of or packed private procedure program property protected public published record set shl shr type unit uses var xor"),
        controls = words("begin break case continue do downto else end except exit finally for goto if raise repeat then to try until while with"),
        constants = words("true false nil"), types = words("integer boolean char string real double byte word cardinal"),
        defWords = words("function procedure"), lineComments = listOf("//"), quotes = "'", caseInsensitive = true,
        early = listOf(span("\\{", "\\}", COMMENT), span("\\(\\*", "\\*\\)", COMMENT)),
    )
    private val D_LANG = Lang(
        "D",
        keywords = words("abstract alias align asm auto class const delegate enum export extern final function immutable import inout interface invariant lazy mixin module new nothrow override package private protected public pure ref shared static struct super synchronized template this typeof union unittest version void"),
        controls = words("assert break case catch continue default do else finally for foreach goto if return scope switch throw try while with"),
        constants = words("true false null"), types = words("bool byte ubyte short ushort int uint long ulong float double real char wchar dchar string size_t"),
        typeWords = words("class struct interface enum union"), lineComments = listOf("//"), blockComments = true,
        quotes = "\"'`", capitalizedTypes = true, early = listOf(span("/\\+", "\\+/", COMMENT)),
    )
    private val CRYSTAL = Lang(
        "Crystal",
        keywords = words("abstract alias annotation class def enum extend fun include lib macro module private protected require self struct super"),
        controls = words("begin break case do else elsif end ensure for if in next rescue return then unless until when while yield"),
        constants = words("true false nil"), defWords = words("def macro fun"), typeWords = words("class module struct enum"),
        lineComments = listOf("#"), capitalizedTypes = true,
        extras = listOf("""(?<![:\w]):[A-Za-z_]\w*[?!]?""" to CONSTANT, """@@?[A-Za-z_]\w*""" to PROPERTY),
    )
    private val HAXE = Lang(
        "Haxe",
        keywords = words("abstract cast class dynamic enum extends extern final function implements import inline interface macro new override package private public static super this typedef untyped using var"),
        controls = words("break case catch continue default do else for if return switch throw try while"),
        constants = words("true false null"), defWords = words("function"), typeWords = words("class interface enum typedef abstract"),
        lineComments = listOf("//"), blockComments = true, capitalizedTypes = true,
    )
    private val SOLIDITY = Lang(
        "Solidity",
        keywords = words("abstract anonymous constant constructor contract emit enum error event external fallback function immutable import indexed interface internal is library mapping memory modifier new override payable pragma private public pure receive returns storage struct type using view virtual"),
        controls = words("assert break catch continue do else for if require return revert try unchecked while"),
        constants = words("true false"), types = words("address bool string bytes bytes32 int int256 uint uint8 uint16 uint32 uint64 uint128 uint256"),
        defWords = words("function modifier event"), typeWords = words("contract interface library struct enum"),
        lineComments = listOf("//"), blockComments = true, capitalizedTypes = true,
    )
    private val PROTOBUF = Lang(
        "Protocol Buffers",
        keywords = words("enum extend import message oneof option optional package repeated required reserved returns rpc service stream syntax to"),
        constants = words("true false"), types = words("double float int32 int64 uint32 uint64 sint32 sint64 fixed32 fixed64 sfixed32 sfixed64 bool string bytes map"),
        defWords = words("rpc"), typeWords = words("message enum service"), lineComments = listOf("//"), blockComments = true,
    )
    private val GRAPHQL = Lang(
        "GraphQL",
        keywords = words("directive enum extend fragment implements input interface mutation on query scalar schema subscription type union"),
        constants = words("true false null"), types = words("Int Float String Boolean ID"),
        typeWords = words("type interface enum input union scalar"), lineComments = listOf("#"), quotes = "\"",
        tripleQuotes = true, capitalizedTypes = true,
        extras = listOf("""[$][A-Za-z_]\w*""" to PROPERTY, """@[A-Za-z_]\w*""" to FUNCTION),
    )
    private val CMAKE = Lang(
        "CMake", controls = words("if else elseif endif foreach endforeach while endwhile break continue return function endfunction macro endmacro"),
        constants = words("on off true false"), lineComments = listOf("#"), quotes = "\"", caseInsensitive = true,
        early = listOf(span("#\\[\\[", "\\]\\]", COMMENT)),
        extras = listOf("""[$](?:ENV)?\{[^}\n]*\}""" to PROPERTY),
    )
    private val NIX = Lang(
        "Nix", keywords = words("assert import inherit let in rec with or"), controls = words("if then else"),
        constants = words("true false null"), lineComments = listOf("#"), blockComments = true, quotes = "\"",
        early = listOf(span("''", "''(?![$'\\\\])", STRING)),
    )
    private val HCL = Lang(
        "Terraform", keywords = words("resource data variable output module provider terraform locals"),
        controls = words("for in if for_each count"), constants = words("true false null"),
        types = words("string number bool list map set object tuple any"),
        lineComments = listOf("#", "//"), blockComments = true, quotes = "\"",
    )
    private val GLSL = Lang(
        "GLSL", keywords = words("attribute const uniform varying layout in out inout struct precision highp mediump lowp flat smooth"),
        controls = words("break case continue default discard do else for if return switch while"),
        constants = words("true false"),
        types = words("void bool int uint float double vec2 vec3 vec4 ivec2 ivec3 ivec4 bvec2 bvec3 bvec4 mat2 mat3 mat4 sampler2D samplerCube"),
        typeWords = words("struct"), lineComments = listOf("//"), blockComments = true,
        extras = listOf("""(?m:^[ \t]*#[ \t]*[A-Za-z]+)""" to CONTROL),
    )
    private val FORTRAN = Lang(
        "Fortran",
        keywords = words("allocatable allocate contains dimension function implicit integer intent interface module none parameter program pure real character logical complex subroutine type use"),
        controls = words("call case continue cycle do else elseif end enddo endif exit goto if return select stop then where while"),
        defWords = words("function subroutine"), lineComments = listOf("!"), caseInsensitive = true,
    )
    private val ADA = Lang(
        "Ada",
        keywords = words("abstract access aliased all and array body constant delta digits function generic in is limited mod new not null of or others out package pragma private procedure protected record renames subtype tagged task type use with xor"),
        controls = words("accept begin case declare delay do else elsif end entry exception exit for goto if loop raise requeue return select terminate then until when while"),
        constants = words("true false"), defWords = words("function procedure"), typeWords = words("type subtype"),
        lineComments = listOf("--"), quotes = "\"", caseInsensitive = true,
    )
    private val ASSEMBLY = Lang(
        "Assembly", lineComments = listOf(";", "//"), blockComments = true, calls = false,
        extras = listOf("""(?m:^[ \t]*[A-Za-z_.$][\w.$]*:)""" to FUNCTION, """(?m:^[ \t]*\.[A-Za-z_]\w*)""" to CONTROL),
    )
    private val VERILOG = Lang(
        "Verilog",
        keywords = words("always always_comb always_ff assign enum initial inout input localparam logic module endmodule output parameter reg signed struct typedef wire"),
        controls = words("begin case default else end endcase endfunction for forever function generate endgenerate if negedge posedge repeat task endtask while"),
        typeWords = words("module"), lineComments = listOf("//"), blockComments = true, quotes = "\"",
        extras = listOf("""\d*'[sS]?[bBoOdDhH][0-9a-fA-FxXzZ_?]+""" to NUMBER, """`[A-Za-z_]\w*""" to CONTROL),
    )
    private val VHDL = Lang(
        "VHDL",
        keywords = words("all and architecture array attribute component constant downto entity generic in inout is library map of or out package port signal subtype to type use variable xor not"),
        controls = words("begin case else elsif end for if loop process return then wait when while"),
        types = words("std_logic std_logic_vector integer boolean bit bit_vector unsigned signed natural positive"),
        lineComments = listOf("--"), quotes = "\"", caseInsensitive = true,
        extras = listOf("""'[01ZXUWLH-]'""" to STRING),
    )
    private val TCL = Lang(
        "Tcl", keywords = words("proc set global variable namespace package puts expr upvar uplevel"),
        controls = words("break catch continue else elseif error for foreach if return switch while"),
        defWords = words("proc"), lineComments = listOf("#"), quotes = "\"", calls = false,
        extras = listOf("""[$](?:\{[^}\n]*\}|[A-Za-z_:]\w*)""" to PROPERTY),
    )
    private val PRISMA = Lang(
        "Prisma", keywords = words("datasource enum generator model type view"), constants = words("true false"),
        types = words("String Boolean Int BigInt Float Decimal DateTime Json Bytes"),
        typeWords = words("model enum type view"), lineComments = listOf("//"), quotes = "\"", capitalizedTypes = true,
        extras = listOf("""@@?[A-Za-z_][\w.]*""" to FUNCTION),
    )
    private val VUE = Lang("Vue", Family.MARKUP, block = "<!--" to "-->")
    private val SVELTE = Lang("Svelte", Family.MARKUP, block = "<!--" to "-->")
    private val ASTRO = Lang("Astro", Family.MARKUP, block = "<!--" to "-->")

    val byExtension: List<Pair<String, Lang>> = listOf(
        "lua rockspec" to LUA, "luau" to LUAU, "zig zon" to ZIG, "r" to R_LANG, "jl" to JULIA, "hs" to HASKELL,
        "elm" to ELM, "ex exs" to ELIXIR, "erl hrl" to ERLANG, "clj cljs cljc edn" to CLOJURE,
        "lisp lsp cl el scm rkt" to LISP, "pl pm" to PERL, "ps1 psm1 psd1" to POWERSHELL, "bat cmd" to BATCH,
        "m mm" to OBJC, "groovy" to GROOVY, "nim nims nimble" to NIM, "ml mli" to OCAML, "fs fsi fsx" to FSHARP,
        "pas pp dpr" to PASCAL, "d" to D_LANG, "cr" to CRYSTAL, "hx" to HAXE, "sol" to SOLIDITY, "proto" to PROTOBUF,
        "graphql gql" to GRAPHQL, "cmake" to CMAKE, "nix" to NIX, "tf tfvars hcl" to HCL,
        "glsl vert frag geom comp" to GLSL, "f f90 f95 f03 f08" to FORTRAN, "adb ads" to ADA, "asm s" to ASSEMBLY,
        "v vh sv svh" to VERILOG, "vhd vhdl" to VHDL, "tcl" to TCL, "prisma" to PRISMA, "vue" to VUE,
        "svelte" to SVELTE, "astro" to ASTRO,
    )

    val byFileName: Map<String, Lang> = mapOf("cmakelists.txt" to CMAKE)
}
