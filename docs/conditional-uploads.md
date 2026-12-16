# Conditional uploads and conflict handling

CryptoMako Android uses S3-style preconditions on vault ciphertext writes:

| Operation | Precondition |
|-----------|----------------|
| New file (`uploadCleartextFile`) | `If-None-Match: *` on a free name (`name`, or `name 2.ext`, … when taken) |
| Overwrite (`createOrOverwriteFile`) | `If-Match` on the ETag from the last read / listing |
| Conflict copy | `If-None-Match: *` on the generated name |

On **412/409** (or `ObjectStoreException.PreconditionFailed`), the vault layer surfaces `VaultException.Conflict` and does not overwrite. Callers should save a conflict copy via `VaultSession.saveConflictCopy`.

## Backends

| Backend | Conditional PUT | Fallback |
|---------|-----------------|----------|
| **S3** (`:s3` / `S3ObjectStore`) | Native `If-Match` / `If-None-Match` on PUT | If the provider returns HTTP 400 rejecting conditional headers, retries once without conditions after a HEAD check (same as Linux client). |
| **Local filesystem** (`LocalFilesystemObjectStore`) | HEAD check on size+mtime ETag immediately before write | Always (no native object preconditions). Small race window remains, matching the Linux `localStore` behavior. |
| **SAF / backup source** | Not applicable — reads are local; writes go through the vault `ObjectStore` above. |

There is no separate WebDAV client in the Android app today; when one is added it should implement `putObjectIf` with the provider’s conditional write support, or document the same HEAD fallback here.