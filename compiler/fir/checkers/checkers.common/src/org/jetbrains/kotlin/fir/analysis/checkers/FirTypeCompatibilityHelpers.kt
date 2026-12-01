/*
 * Copyright 2010-2024 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.fir.analysis.checkers

import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.SessionHolder
import org.jetbrains.kotlin.fir.StandardTypes
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.collectUpperBounds
import org.jetbrains.kotlin.fir.declarations.isFullValueClass
import org.jetbrains.kotlin.fir.declarations.isInlineClass
import org.jetbrains.kotlin.fir.declarations.utils.*
import org.jetbrains.kotlin.fir.expressions.FirExpression
import org.jetbrains.kotlin.fir.expressions.FirSmartCastExpression
import org.jetbrains.kotlin.fir.isPlatformValueClass
import org.jetbrains.kotlin.fir.isPrimitiveType
import org.jetbrains.kotlin.fir.resolve.fullyExpandedType
import org.jetbrains.kotlin.fir.resolve.toClassSymbol
import org.jetbrains.kotlin.fir.resolve.toRegularClassSymbol
import org.jetbrains.kotlin.fir.scopes.platformClassMapper
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirRegularClassSymbol
import org.jetbrains.kotlin.fir.types.*
import org.jetbrains.kotlin.fir.types.withNullability
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.StandardClassIds
import org.jetbrains.kotlin.utils.addToStdlib.ifNotEmpty
import kotlin.collections.plus
import kotlin.to

class TypeInfo(
    val type: ConeKotlinType,
    val directType: ConeKotlinType,
    val canHaveSubtypesAccordingToK1: Boolean,
) {
    override fun toString(): String = "$type"
}

context(holder: SessionHolder)
val TypeInfo.isEnumClass: Boolean get() = fmap { it.toClassSymbol(holder.session)?.isEnumClass == true }

val TypeInfo.isPrimitive: Boolean get() = fmap { it.isPrimitiveOrNullablePrimitive }

context(holder: SessionHolder)
val TypeInfo.isBuiltin: Boolean get() = fmap { it.toClassSymbol(holder.session)?.isBuiltin == true }

context(holder: SessionHolder)
val TypeInfo.isFullValueClassOrObject: Boolean
    get() = fmap {
        val symbol = it.toClassSymbol(holder.session)
        symbol is FirRegularClassSymbol &&
                (symbol.isFullValueClass || symbol.isPlatformValueClass(holder.session) || symbol.isMappedToPlatformValueClass(holder.session))
    }

context(holder: SessionHolder)
val TypeInfo.isInlineValueClass: Boolean get() = fmap { it.toRegularClassSymbol(holder.session)?.isInlineClass == true }

context(holder: SessionHolder)
val TypeInfo.isAnnotationClass: Boolean get() = fmap { it.toClassSymbol(holder.session)?.isAnnotationClass == true }

context(holder: SessionHolder)
val TypeInfo.isDataClassOrObject: Boolean get() = fmap { it.toClassSymbol(holder.session)?.isData == true }

context(holder: SessionHolder)
val TypeInfo.isFinal: Boolean get() = fmap { it.toClassSymbol(holder.session)?.isFinalClass == true }

context(holder: SessionHolder)
val TypeInfo.isClass: Boolean get() = fmap { it.toClassSymbol(holder.session)?.isClass == true }

private val FirClassSymbol<*>.isBuiltin get() = isPrimitiveType() || classId == StandardClassIds.String || isEnumClass

context(holder: SessionHolder)
internal val TypeInfo.isNullableEnum get() = isEnumClass && type.isMarkedOrFlexiblyNullable

context(holder: SessionHolder)
val TypeInfo.isValueClass: Boolean
    get() = isInlineValueClass || isFullValueClassOrObject

context(holder: SessionHolder)
val TypeInfo.isStructuralClass: Boolean
    get() = isValueClass || isDataClassOrObject || isEnumClass || isAnnotationClass

context(holder: SessionHolder)
internal fun TypeInfo.isIdentityLess(session: FirSession): Boolean =
    session.identityLessPlatformDeterminer.isIdentityLess(this) || isValueClass

internal val TypeInfo.isNotNullPrimitive get() = isPrimitive && !type.isMarkedOrFlexiblyNullable

private val FirClassSymbol<*>.isFinalClass get() = isClass && isFinal

// NB: This is what RULES1 means then it says "class".
private val FirClassSymbol<*>.isClass get() = !isInterface

internal fun ConeKotlinType.isEnum(session: FirSession): Boolean = toRegularClassSymbol(session)?.isEnumClass == true

internal fun ConeKotlinType.isClass(session: FirSession): Boolean = toRegularClassSymbol(session) != null

fun TypeInfo.fmap(check: (ConeKotlinType) -> Boolean): Boolean {
    fun ConeKotlinType.fmap(check: (ConeKotlinType) -> Boolean): Boolean = when (this) {
        is ConeIntersectionType -> this.intersectedTypes.any { it.fmap(check) }
        is ConeUnionType -> this.primaryType.fmap(check) && this.richErrorTypes.all { it.fmap(check) }
        else -> check(this)
    }

    return type.fmap(check)
}

fun ConeKotlinType.toTypeInfo(session: FirSession): TypeInfo {
    val bounds = collectUpperBounds(session.typeContext).map { it.replaceArgumentsWithStarProjections() }
    val type = bounds.ifNotEmpty { ConeTypeIntersector.intersectTypes(session.typeContext, this) }?.fullyExpandedType(session)
        ?: StandardTypes.NullableAny

    return TypeInfo(
        type, directType = this,
        // In K1's intersector, `canHaveSubtypes()` is called for `nullabilityStripped`.
        withNullability(nullable = false, session.typeContext).canHaveSubtypesAccordingToK1(session),
    )
}

internal fun ConeKotlinType.toKotlinTypeIfPlatform(session: FirSession): ConeClassLikeType? =
    session.platformClassMapper.getCorrespondingKotlinClass(classId)?.constructClassLikeType(typeArguments, isMarkedNullable, attributes)

internal fun ConeKotlinType.toPlatformTypeIfKotlin(session: FirSession): ConeClassLikeType? =
    session.platformClassMapper.getCorrespondingPlatformClass(classId)?.constructClassLikeType(typeArguments, isMarkedNullable, attributes)

class ArgumentInfo(
    val argument: FirExpression,
    val userType: ConeKotlinType,
    val originalType: ConeKotlinType,
    val session: FirSession,
) {
    val smartCastType: ConeKotlinType by lazy { userType.fullyExpandedType(session) }

    val originalTypeInfo: TypeInfo get() = originalType.toTypeInfo(session)

    val smartCastTypeInfo: TypeInfo get() = smartCastType.toTypeInfo(session)

    override fun toString(): String = "${argument.source?.text} :: $userType"
}

@Suppress("RecursivePropertyAccessor")
private val FirExpression.mostOriginalTypeIfSmartCast: ConeKotlinType
    get() = when (this) {
        is FirSmartCastExpression -> originalExpression.mostOriginalTypeIfSmartCast
        else -> resolvedType
    }

context(context: CheckerContext)
internal fun FirExpression.toArgumentInfo(): ArgumentInfo {
    // Don't report any warnings based on unstable smart casts.
    val expressionWithStableType = when (this) {
        is FirSmartCastExpression -> this.takeIf { isStable } ?: originalExpression
        else -> this
    }

    return ArgumentInfo(
        expressionWithStableType,
        userType = expressionWithStableType.resolvedType.finalApproximationOrSelf(),
        originalType = expressionWithStableType.mostOriginalTypeIfSmartCast.fullyExpandedType().finalApproximationOrSelf(),
        context.session,
    )
}

private data class DisjointComponentAddress(val classId: ClassId, val parent: DisjointComponentAddress?) {
    companion object {
        val ANY = DisjointComponentAddress(StandardClassIds.Any, null)
        val NON_ERROR = DisjointComponentAddress(StandardClassIds.NonError, ANY)
        val RICH_ERROR = DisjointComponentAddress(StandardClassIds.RichError, ANY)
    }
}

context(sessionHolder: SessionHolder)
private fun ConeKotlinType.toAddress(): DisjointComponentAddress {
    val symbol = toRegularClassSymbol()

    return when {
        isAnyOrNullableAny -> DisjointComponentAddress.ANY
        classId == StandardClassIds.RichError -> DisjointComponentAddress.RICH_ERROR
        symbol != null && symbol.isRichError -> DisjointComponentAddress(symbol.classId, DisjointComponentAddress.RICH_ERROR)
        else -> DisjointComponentAddress.NON_ERROR
    }
}

private fun DisjointComponentAddress.toParentAddress(): DisjointComponentAddress? = parent

context(sessionHolder: SessionHolder)
private fun ConeKotlinType.toDisjointComponents(): Map<DisjointComponentAddress, ConeKotlinType> = when {
    this !is ConeUnionType -> mapOf(toAddress() to this)
    else -> richErrorTypes.associateBy { it.toAddress() } + (primaryType.toAddress() to primaryType)
}

private fun Map<DisjointComponentAddress, ConeKotlinType>.findComponentFor(address: DisjointComponentAddress): ConeKotlinType? {
    this[address]?.let { return it }
    return address.toParentAddress()?.let(::findComponentFor)
}

context(context: CheckerContext)
fun alignDisjointComponents(a: ConeKotlinType, b: ConeKotlinType): Set<Pair<ConeKotlinType, ConeKotlinType>> {
    val ownDisjointComponents = a.toDisjointComponents()
    val otherDisjointComponents = b.toDisjointComponents()

    return buildSet {
        ownDisjointComponents.forEach { [address, component] ->
            val otherComponent = otherDisjointComponents.findComponentFor(address) ?: return@forEach
            add(component to otherComponent)
        }
        otherDisjointComponents.forEach { [address, component] ->
            val ownComponent = ownDisjointComponents.findComponentFor(address) ?: return@forEach
            add(ownComponent to component)
        }
    }
}

private fun ConeKotlinType.getCounterpartRelativelyToPlatform(session: FirSession): ConeKotlinType? =
    toKotlinTypeIfPlatform(session) ?: toPlatformTypeIfKotlin(session)

/**
 * This function de-facto replicates a single-side check from [org.jetbrains.kotlin.types.CastDiagnosticsUtil.isRelated].
 */
context(context: CheckerContext)
private fun ConeKotlinType.isSubtypeOf(other: ConeKotlinType): Boolean {
    val isDirectSubtype = isSubtypeOf(other, context.session)
    val counterpart = other.getCounterpartRelativelyToPlatform(context.session)
    return isDirectSubtype || counterpart?.let { isSubtypeOf(it, context.session) } == true
}

context(context: CheckerContext)
private fun ConeKotlinType.makeNotNull(): ConeKotlinType = withNullability(nullable = false, context.session.typeContext)

context(context: CheckerContext)
internal fun areUnrelated(a: TypeInfo, b: TypeInfo): Boolean =
    alignDisjointComponents(a.type, b.type).all { [aType, bType] ->
        val aNotNull = aType.makeNotNull()
        val bNotNull = bType.makeNotNull()
        !aNotNull.isSubtypeOf(bNotNull) && !bNotNull.isSubtypeOf(aNotNull)
    }

context(context: CheckerContext)
internal fun areRelated(a: TypeInfo, b: TypeInfo): Boolean = !areUnrelated(a, b)

/**
 * See [KT-57779](https://youtrack.jetbrains.com/issue/KT-57779) for more information.
 */
context(context: CheckerContext)
internal fun shouldReportAsPerRules1(l: TypeInfo, r: TypeInfo): Boolean {
    val oneIsFinal = l.isFinal || r.isFinal
    val bothAreConcrete = l.type is ConeClassLikeType && r.type is ConeClassLikeType
    val bothAreClasses = l.isClass && r.isClass

    return when {
        oneIsFinal -> areUnrelated(l, r)
        bothAreConcrete && bothAreClasses -> areUnrelated(l, r)
        else -> false
    }
}

context(context: CheckerContext)
internal fun shouldReportWeakEqualityBoundWarning(
    l: TypeInfo, r: TypeInfo,
    lBound: TypeInfo, rBound: TypeInfo,
): Boolean {
    return !l.type.makeNotNull().isSubtypeOf(rBound.type.makeNotNull()) && !r.type.makeNotNull().isSubtypeOf(lBound.type.makeNotNull())
}
