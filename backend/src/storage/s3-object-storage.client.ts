import {
  BucketLocationConstraint,
  CreateBucketCommand,
  DeleteObjectCommand,
  GetObjectCommand,
  HeadBucketCommand,
  paginateListObjectsV2,
  PutObjectCommand,
  S3Client,
  S3ServiceException,
} from '@aws-sdk/client-s3';
import { getSignedUrl } from '@aws-sdk/s3-request-presigner';
import { Readable } from 'node:stream';
import type { ObjectStorageClient } from './minio-storage.service';

export class S3ObjectStorageClient implements ObjectStorageClient {
  constructor(private readonly client: S3Client) {}

  presignedPutObject(bucket: string, key: string, expiry: number) {
    return getSignedUrl(
      this.client,
      new PutObjectCommand({ Bucket: bucket, Key: key }),
      { expiresIn: expiry },
    );
  }

  presignedGetObject(bucket: string, key: string, expiry: number) {
    return getSignedUrl(
      this.client,
      new GetObjectCommand({ Bucket: bucket, Key: key }),
      { expiresIn: expiry },
    );
  }

  async putObject(
    bucket: string,
    key: string,
    body: Buffer,
    size?: number,
    metadata?: Record<string, string>,
  ): Promise<void> {
    await this.client.send(
      new PutObjectCommand({
        Bucket: bucket,
        Key: key,
        Body: body,
        ContentLength: size,
        ContentType: metadata?.['Content-Type'],
      }),
    );
  }

  async getObject(bucket: string, key: string): Promise<Readable> {
    const { Body } = await this.client.send(
      new GetObjectCommand({ Bucket: bucket, Key: key }),
    );
    if (!(Body instanceof Readable)) {
      throw new Error('Le stockage S3 n’a pas renvoyé un flux lisible.');
    }
    return Body;
  }

  async bucketExists(bucket: string): Promise<boolean> {
    try {
      await this.client.send(new HeadBucketCommand({ Bucket: bucket }));
      return true;
    } catch (error) {
      if (
        error instanceof S3ServiceException &&
        error.$metadata.httpStatusCode === 404
      ) {
        return false;
      }
      throw error;
    }
  }

  async makeBucket(bucket: string, region?: string): Promise<void> {
    await this.client.send(
      new CreateBucketCommand({
        Bucket: bucket,
        CreateBucketConfiguration:
          region && region !== 'us-east-1'
            ? { LocationConstraint: region as BucketLocationConstraint }
            : undefined,
      }),
    );
  }

  async removeObject(bucket: string, key: string): Promise<void> {
    await this.client.send(new DeleteObjectCommand({ Bucket: bucket, Key: key }));
  }

  listObjectsV2(bucket: string, prefix?: string, recursive = false): Readable {
    return Readable.from(this.listObjects(bucket, prefix, recursive), {
      objectMode: true,
    });
  }

  private async *listObjects(
    bucket: string,
    prefix: string | undefined,
    recursive: boolean,
  ) {
    const pages = paginateListObjectsV2(
      { client: this.client },
      { Bucket: bucket, Prefix: prefix, Delimiter: recursive ? undefined : '/' },
    );
    for await (const page of pages) {
      for (const object of page.Contents ?? []) {
        yield { name: object.Key, lastModified: object.LastModified };
      }
    }
  }
}
