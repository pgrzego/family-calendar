package pl.pandadev.calendar.data.sync

import aws.sdk.kotlin.runtime.auth.credentials.StaticCredentialsProvider
import aws.sdk.kotlin.services.s3.S3Client
import aws.sdk.kotlin.services.s3.model.DeleteObjectRequest
import aws.sdk.kotlin.services.s3.model.GetObjectRequest
import aws.sdk.kotlin.services.s3.model.ListObjectsV2Request
import aws.sdk.kotlin.services.s3.model.NoSuchKey
import aws.sdk.kotlin.services.s3.model.PutObjectRequest
import aws.smithy.kotlin.runtime.SdkBaseException
import aws.smithy.kotlin.runtime.ServiceException
import aws.smithy.kotlin.runtime.auth.awscredentials.Credentials
import aws.smithy.kotlin.runtime.client.config.RequestHttpChecksumConfig
import aws.smithy.kotlin.runtime.client.config.ResponseHttpChecksumConfig
import aws.smithy.kotlin.runtime.content.ByteStream
import aws.smithy.kotlin.runtime.content.toByteArray
import aws.smithy.kotlin.runtime.net.url.Url
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * The mailbox in an OVHcloud Object Storage bucket in Warsaw, over the S3 API with AWS Signature
 * V4 (doc/sync.md, Storage). Requests carry no optional checksums, which S3-compatible services
 * don't all accept.
 */
internal class S3Mailbox(
    private val bucketName: String,
    accessKeyId: String,
    secretAccessKey: String,
) : Mailbox {
    private val client = S3Client {
        region = REGION
        endpointUrl = Url.parse(ENDPOINT)
        forcePathStyle = true
        credentialsProvider = StaticCredentialsProvider(
            Credentials(accessKeyId = accessKeyId, secretAccessKey = secretAccessKey),
        )
        requestChecksumCalculation = RequestHttpChecksumConfig.WHEN_REQUIRED
        responseChecksumValidation = ResponseHttpChecksumConfig.WHEN_REQUIRED
    }

    override suspend fun get(key: String, maxBytes: Int): ByteArray? = call {
        try {
            client.getObject(GetObjectRequest { bucket = bucketName; this.key = key }) { response ->
                // SEC-NET-6: the size is checked first; the content is authenticated only once it's all here.
                val size = response.contentLength ?: response.body?.contentLength
                if (size == null || size > maxBytes) null else response.body?.toByteArray() ?: ByteArray(0)
            } ?: throw MailboxException(MailboxException.Kind.TOO_LARGE, "file too large")
        } catch (e: NoSuchKey) {
            null
        }
    }

    override suspend fun put(key: String, bytes: ByteArray) {
        call {
            client.putObject(
                PutObjectRequest {
                    bucket = bucketName
                    this.key = key
                    body = ByteStream.fromBytes(bytes)
                    contentType = CONTENT_TYPE
                },
            )
        }
    }

    override suspend fun list(prefix: String, startAfter: String?): List<String> = call {
        val keys = mutableListOf<String>()
        var token: String? = null
        do {
            val response = client.listObjectsV2(
                ListObjectsV2Request {
                    bucket = bucketName
                    this.prefix = prefix
                    this.startAfter = startAfter
                    continuationToken = token
                },
            )
            response.contents?.mapNotNullTo(keys) { it.key }
            token = response.nextContinuationToken.takeIf { response.isTruncated == true }
        } while (token != null)
        keys
    }

    override suspend fun delete(key: String) {
        call { client.deleteObject(DeleteObjectRequest { bucket = bucketName; this.key = key }) }
    }

    override fun close() {
        client.close()
    }

    private suspend fun <T> call(block: suspend () -> T): T =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ServiceException) {
            val code = e.sdkErrorMetadata.errorCode
            throw MailboxException(kindOf(code), "storage error ${code ?: "unknown"}", e)
        } catch (e: SdkBaseException) {
            throw MailboxException(MailboxException.Kind.OFFLINE, "storage not reachable", e)
        } catch (e: IOException) {
            throw MailboxException(MailboxException.Kind.OFFLINE, "storage not reachable", e)
        }

    private fun kindOf(code: String?): MailboxException.Kind = when (code) {
        "AccessDenied", "InvalidAccessKeyId", "SignatureDoesNotMatch", "Forbidden" ->
            MailboxException.Kind.ACCESS_DENIED
        "NoSuchBucket" -> MailboxException.Kind.BUCKET_NOT_FOUND
        "RequestTimeTooSkewed" -> MailboxException.Kind.CLOCK_SKEW
        else -> MailboxException.Kind.SERVER
    }

    companion object {
        const val ENDPOINT = "https://s3.waw.io.cloud.ovh.net"
        const val REGION = "waw"
        private const val CONTENT_TYPE = "application/octet-stream"
    }
}
