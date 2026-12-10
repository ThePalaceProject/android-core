# Google Play requires at least 25% obfuscation (Feb 2027, apps with >10 MB
# uncompressed DEX). Obfuscation is enabled here for third-party code.
# All first-party code (the PalaceProject modules) is kept out of R8's rename
# pass: its behavior depends on class and member names, e.g.
#   - serialized bookmark kinds / "@type" strings derived from class names
#     (SerializedBookmarks),
#   - persisted settings written via parameters.javaClass.simpleName
#     (DBQAccountRegistrySettingsPut),
#   - Serializable BookmarkKind objects passed between activities,
#   - user-facing strings built from simpleName (book revocation notices,
#     logging prefixes),
#   - Jackson resolves generic type names for the webpub dependency and
#     resolves first-party classes (e.g. BookmarkKind kinds) by reflection.
# Keeping members intact also retains signatures for kotlin-reflect.
-keep class org.nypl.simplified.** {
    *;
}

-keep class org.librarysimplified.** {
    *;
}

# Everything under org.thepalaceproject is first-party (PalaceProject):
# the app modules, the internal databases, and the org.thepalaceproject
# published libraries (webpub-core, drm-core, audiobook, theme, etc.).
-keep class org.thepalaceproject.** {
    *;
}

-dontwarn javax.xml.transform.stax.StAXSource
-dontwarn javax.xml.transform.stax.StAXResult
-dontwarn com.sun.activation.registries.LogSupport
-dontwarn com.sun.activation.registries.MailcapFile
-dontwarn java.awt.datatransfer.DataFlavor
-dontwarn java.awt.datatransfer.Transferable
-dontwarn java.sql.JDBCType
-dontwarn org.bouncycastle.jsse.BCSSLParameters
-dontwarn org.bouncycastle.jsse.BCSSLSocket
-dontwarn org.bouncycastle.jsse.provider.BouncyCastleJsseProvider
-dontwarn org.conscrypt.Conscrypt
-dontwarn org.conscrypt.Conscrypt$Version
-dontwarn org.conscrypt.ConscryptHostnameVerifier
-dontwarn org.openjsse.javax.net.ssl.SSLParameters
-dontwarn org.openjsse.javax.net.ssl.SSLSocket
-dontwarn org.openjsse.net.ssl.OpenJSSE
-dontwarn aQute.bnd.annotation.spi.ServiceProvider
-dontwarn com.io7m.immutables.styles.ImmutablesStyleType
-dontwarn org.immutables.value.Value$Default
-dontwarn org.immutables.value.Value$Immutable
-dontwarn org.immutables.value.Value$Modifiable
-dontwarn org.immutables.value.Value$Parameter
-dontwarn org.joda.convert.FromString
-dontwarn org.joda.convert.ToString
-dontwarn org.osgi.annotation.versioning.ConsumerType
-dontwarn org.osgi.annotation.versioning.ProviderType
-dontwarn org.osgi.annotation.bundle.Export
-dontwarn org.osgi.annotation.versioning.Version
-dontwarn org.apache.xml.resolver.**
-dontwarn org.w3c.dom.ElementTraversal
-dontwarn org.w3c.dom.events.*
-dontwarn org.w3c.dom.ls.*
-dontwarn org.w3c.dom.ranges.*
-dontwarn org.w3c.dom.traversal.*
-dontwarn org.w3c.dom.views.*
-dontwarn com.google.android.datatransport.ProductData
-dontwarn org.readium.sdk.android.**

-keep class ch.qos.logback.classic.pattern.*Converter {
    <init>();
}

-keep class ch.qos.logback.core.rolling.helper.*Converter {
    <init>();
}

-keep class org.librarysimplified.viewer.pdf.pdfjs.PdfServer$* {
    <init>();
}

-keepattributes Signature, InnerClasses, EnclosingMethod

-keep class io.audioengine.mobile.** {
    *;
}

# Retrofit under R8 full mode.
#
# In R8 full mode (the default in current AGP) generic signatures are
# stripped from classes that are not kept. Retrofit resolves service method
# return types reflectively (Method.getGenericReturnType), so once
# rx.Observable, retrofit2.Response, and kotlin.coroutines.Continuation lose
# their signatures the generated proxy throws
#   ClassCastException: java.lang.Class cannot be cast to
#       java.lang.reflect.ParameterizedType
#   IllegalArgumentException: Unable to create call adapter for class rx.Observable
# (observed on io.audioengine.mobile.AudioEngineService: getPlaylist, content).
#
# The consumer rules bundled with retrofit 2.6.4 predate these fixes, and
# 2.6.4 cannot be upgraded, so the rules Retrofit added upstream are
# duplicated here:
#   https://github.com/square/retrofit/issues/3751  (same ClassCastException at HttpServiceMethod.parseAnnotations:46)
#   https://github.com/square/retrofit/issues/3774  (crash with R8 full mode, generics and Rx)
#   https://github.com/square/retrofit/pull/3886    (keep rule for the generic signature of return types, merged 2023-05-05)

# Keep the generic signature of each service method's return type (<3> is
# the return type of the matched method), e.g. rx.Observable.
-if interface * { @retrofit2.http.* public *** *(...); }
-keep,allowoptimization,allowshrinking,allowobfuscation class <3>

# Suspend functions: the real return type is the type argument of Continuation.
-keep,allowoptimization,allowshrinking,allowobfuscation class kotlin.coroutines.Continuation

# retrofit2.Response<T> occurs as a type argument of service methods.
-keep,allowoptimization,allowshrinking,allowobfuscation class retrofit2.Response

# Keep inherited service interfaces (services extending other services).
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation interface * extends <1>

-keep class org.nypl.drm.** {
    *;
}

-keep class com.adobe.** {
    *;
}

-keep class org.readium.sdk.android.** {
    *;
}

# The liblcp native client is used via string-based reflection
# (Class.forName("org.readium.lcp.sdk.Lcp") followed by
# getDeclaredConstructor().newInstance(), in readium-lcp's
# LcpClient.isAvailable). R8 cannot track such references and strips all
# members of the class, so getDeclaredConstructor() raises
# NoSuchMethodException, isAvailable() reports false, and LCP support is
# silently disabled. The liblcp AAR ships no consumer rules.
-keep class org.readium.lcp.sdk.** {
    *;
}

-keep class org.apache.xerces.** {
    *;
}

-keep class org.sqlite.** {
    *;
}

-keep class org.librarysimplified.http.** {
    *;
}

# RxJava 1.x (io.reactivex:rxjava) internal queues.
#
# The queues in rx.internal.util.unsafe resolve their field offsets at
# class-init time via reflection by name, e.g.
#   SpscArrayQueueProducerFields.<clinit>:
#     P_INDEX_OFFSET = UnsafeAccess.addressOf(
#         SpscArrayQueueProducerFields.class, "producerIndex")
# which does Class.getDeclaredField("producerIndex").
#
# In R8 full mode the direct field read in SpscArrayQueue.offer()
# (`final long index = producerIndex;`) is rewritten to a
# sun.misc.Unsafe offset load (the field is already written that way via
# soProducerIndex), so the field itself is removed. The reflective
# getDeclaredField then fails when the class is first initialized, throwing
#   java.lang.InternalError
#     Caused by: java.lang.NoSuchFieldException: No field producerIndex
#         in class Lrx/internal/util/unsafe/SpscArrayQueueProducerFields;
# on the first use of any SpscArrayQueue-backed operator (observeOn, via
# sqlbrite BriteDatabase) - i.e. opening an audiobook.
#
# These are the ProGuard rules documented for RxJava 1.x; they pin the
# reflectively-resolved field names so R8 neither renames nor removes them.
-keepclassmembers class rx.internal.util.unsafe.*ArrayQueue*Field* {
    long producerIndex;
    long consumerIndex;
}
-keepclassmembers class rx.internal.util.unsafe.BaseLinkedQueueProducerNodeRef {
    rx.internal.util.atomic.LinkedQueueNode producerNode;
}
-keepclassmembers class rx.internal.util.unsafe.BaseLinkedQueueConsumerNodeRef {
    rx.internal.util.atomic.LinkedQueueNode consumerNode;
}

# Jackson's JsonNode — string-based allowlist check.
#
# The DmJsonRestrictedDeserializers (com.io7m.dixmont.core) carried by
# webpub-core gates deserializers with string-based canonical-name
# comparisons (WPMModule.createDeserializers()), e.g.
#   java.util.Map<java.lang.String,com.fasterxml.jackson.databind.JsonNode>
# for WPMLinkProperties.extensionProperties (@JsonAnySetter).
#
# Under R8 full mode com.fasterxml.jackson.databind.JsonNode is renamed (to
# e.g. zh3) and its Signature attribute becomes `Lzh3;`, so the runtime type
# canonical name is
#   java.util.Map<java.lang.String,zh3>
# and never matches the whitelist entry, throwing
#   IllegalArgumentException: Deserializing a value of type
#     java.util.Map<java.lang.String,zh3> is not allowed
# which fails the registry page fetch at startup and leaves the app unable to
# populate the library list.
#
# Keeping JsonNode restores the canonical name used in the whitelist check,
# and keeps the generic signature of the (kept) first-party
# WPMLinkProperties.extensionProperties field intact.
-keep class com.fasterxml.jackson.databind.JsonNode {
    *;
}

# Jackson standard-impl annotations — must survive R8.
#
# JSONCanonicalization canonicalizes the audiobook manifest via
#   mapper.treeToValue(objectNode, Map::class.java)
# (FeedbooksSignatureCheck -> JSONCanonicalization.canonicalize). The untyped
# map deserialization goes through Jackson's standard deserializers
# (MapDeserializer, UntypedObjectDeserializer, CollectionDeserializer, ...),
# which carry a class-level @JacksonStdImpl annotation. Jackson's
# ClassUtil.isJacksonStdImpl() reads that annotation at runtime to recognize
# standard deserializers: it drives UntypedObjectDeserializer.resolve()
# (_clearIfStdImpl), MapDeserializer._standardStringKey
# (_isStdKeyDeser -> isDefaultKeyDeserializer) and
# UntypedObjectDeserializer.createContextual() (fast-path instance selection).
#
# R8 full mode strips class-level annotations unless explicitly kept, so
# isJacksonStdImpl() reports "false" for the standard deserializers. The raw
# cached MapDeserializer for the raw Map type (key type Object, content type
# Object, content value handler null) is then treated as a custom deserializer.
# The nested "metadata" -> "http://www.feedbooks.com/audiobooks/rights" map
# is read through the cached, un-contextualized instance, whose value
# deserializer is null, and _readAndBindStringKeyMap() calls
#   valueDes.getObjectIdReader()
# on that null deserializer, throwing:
#   java.lang.NullPointerException: Attempt to invoke virtual method
#   'com.fasterxml.jackson.databind.deser.impl.ObjectIdReader
#    com.fasterxml.jackson.databind.JsonDeserializer.getObjectIdReader()'
#   on a null object reference (through reference chain: java.util.LinkedHashMap["metadata"]->java.util.LinkedHashMap["http://www.feedbooks.com/audiobooks/rights"])
# wrapped as com.fasterxml.jackson.databind.JsonMappingException.
#
# The signature check fails, checkManifest() reports
# PlayerManifestLicenseChecksFailed, and the patron is blocked with
# "Unable to open audio book" / "License checks failed".
-keep @com.fasterxml.jackson.databind.annotation.JacksonStdImpl class com.fasterxml.jackson.databind.** {
    *;
}
-keepattributes RuntimeVisibleAnnotations

# jsoup's entity loader — resource lookup by class.
#
# org.jsoup.nodes.Entities loads its entity tables (entities-base.properties,
# entities-full.properties) at class-init time via
#   Entities.class.getResourceAsStream("entities-base.properties")
# with a relative path, which the class loader resolves relative to the
# *runtime* class of org.jsoup.nodes.Entities. Under R8 full mode that class
# is renamed to a flat name (e.g. py1), so the resource path resolves to the
# classpath root ("entities-base.properties") instead of
# "org/jsoup/nodes/entities-base.properties", the lookup returns null, and
# Properties.load(null) throws
#   NullPointerException: inStream parameter is null
# inside Entities$EscapeMode.<clinit> (via oy1 -> py1), which takes down the
# OPDS acquisition entry parser with
#   java.lang.ExceptionInInitializerError
# Keeping the class name of org.jsoup.nodes.Entities restores the relative
# resource lookup.
-keep class org.jsoup.nodes.Entities {
    *;
}

# WebPub core model classes are (de)serialized reflectively by Jackson
# (WPMManifest / WPMMetadata via WPMMappers.createMapper()). Everything under
# org.thepalaceproject is now kept by the broad rule above, which covers
# webpub.core (kept there because the generic `Signature` attribute must
# survive R8 full mode for the field/parameter signatures Jackson reads,
# and R8 would otherwise shrink the fields as reflectively-only).

# protobuf-javalite (4.x) parses and serializes generated lite messages with a
# reflection-based runtime: GeneratedMessageLite.parsePartialFrom() builds a
# MessageSchema for the message class, and MessageSchema.reflectField() resolves
# every descriptor field by name via Class.getDeclaredField("<name>_") (then
# reads/writes the backing field directly, via sun.misc.Unsafe offsets where
# available). R8 cannot see these reflective accesses and removes fields that
# no app code references. DBSLink1.width_ was removed (linkFromP1 never calls
# getWidth()), so at startup
#   DBAccountProviderDescriptions.parseFromResult -> parseFromProto1 ->
#       descriptionFromP1Bytes -> parser.parseFrom(bytes)
# MessageSchema threw
#   java.lang.RuntimeException: Field width_ for
#       org.thepalaceproject.db.internal.generated.DBSerialization$DBSLink1 not
#       found. Known fields are [bitrate_ , duration_ , height_ , href_ ,
#       relation_ , templated_ , title_ , type_]
# (wrapping java.lang.NoSuchFieldException from Class.getDeclaredField).
#
# This is the rule documented for the lite runtime in protobuf's java/lite.md
# ("R8 rule to make production app builds work"), which documents exactly this
# exception shape.
-keep class * extends com.google.protobuf.GeneratedMessageLite {
    *;
}
