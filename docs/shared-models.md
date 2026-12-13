# Shared on-device models

One folder on the phone holds the GGUF models for all of our apps, so a model
is downloaded once per phone instead of once per app. Jusms is the first
app to use it; the Xpense buyer app (Flutter) and any other app, in any
stack, can use the same folder.

## The folder

- **Suggested location:** `Documents/AI Models` in shared storage
  (`/storage/emulated/0/Documents/AI Models`). The user picks it, or creates
  it, once per app with the system folder picker.
- **Models:** `*.gguf`. A download in progress is `<name>.gguf.part`. Never
  load a `.part` file.
- **Index:** `models.json`, updated by whichever app adds or deletes a model:

```json
{
  "models": [
    {
      "file": "Qwen3.5-0.8B-Q4_K_M.gguf",
      "sha256": "bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517",
      "size": 532517120,
      "source": "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf"
    }
  ]
}
```

The index lets an app trust a file without hashing 500 MB again. When an app
wants a catalog model, it first looks in the folder: if the file is there
and its `sha256` in the index matches, it uses that file. Otherwise it
downloads to `<name>.part`, verifies the checksum, renames the file, and
adds it to the index.

## Why a picked folder

Since Android 11, an app can't read another app's private storage, or other
apps' files in shared storage, without the user's say-so. The Storage
Access Framework (SAF) gives that say-so per folder, with no broad storage
permission, and every stack can use it:

1. Launch `Intent.ACTION_OPEN_DOCUMENT_TREE`, with
   `DocumentsContract.EXTRA_INITIAL_URI` set to
   `content://com.android.externalstorage.documents/document/primary%3ADocuments`.
2. Call `takePersistableUriPermission(treeUri, READ | WRITE)` and save the
   tree URI. Access survives reboots.
3. List the folder with
   `DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, getTreeDocumentId(treeUri))`.
4. Load a model by file descriptor:
   `contentResolver.openFileDescriptor(docUri, "r")`, then hand llama.cpp
   the descriptor itself: `dup(fd)`, `fdopen(dup, "rb")` and
   `llama_model_load_from_file_ptr(file, params)`. llama.cpp mmaps the file,
   so nothing is copied, and the mapping outlives the descriptor.

   Don't pass the path `/proc/self/fd/<fd>`: for files in shared storage,
   re-opening that path is denied ("Permission denied") on current Android
   versions, even though the descriptor itself is readable.

## Jusms (Kotlin)

`jusms/src/main/java/org/jusapps/jusms/llm/SharedModels.kt` implements the
convention: picking the folder, listing models, `.part` downloads, the index,
and opening a descriptor. `LlamaEngine` passes the descriptor to
`nativeLoad` in `jusms/src/main/cpp/llm_jni.cpp`, which loads through
`fdopen` + `llama_model_load_from_file_ptr`.

## Flutter (for example, the Xpense buyer app)

The folder picker and the descriptor need a small platform channel. On the
Kotlin side, in `MainActivity`:

```kotlin
MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "shared_models").setMethodCallHandler { call, result ->
    when (call.method) {
        // Returns the saved tree URI, or null.
        "folder" -> result.success(prefs.getString("tree", null))
        // Opens a model by its document URI and returns the descriptor number.
        // Keep the ParcelFileDescriptor in a map until "close".
        "open" -> {
            val pfd = contentResolver.openFileDescriptor(Uri.parse(call.argument<String>("uri")), "r")!!
            open[pfd.fd] = pfd
            result.success(pfd.fd)
        }
        "close" -> { open.remove(call.argument<Int>("fd"))?.close(); result.success(null) }
        else -> result.notImplemented()
    }
}
```

Dart then passes the returned descriptor to the native side, which loads
with `fdopen(dup(fd), "rb")` and `llama_model_load_from_file_ptr`. Plugins
that only take a path (for example `fllama_cpp` today) need that small
native change: a path under `/proc/self/fd` is refused for shared storage.

The folder picker (`ACTION_OPEN_DOCUMENT_TREE`) and listing can go through
the same channel, or through a pub package that wraps SAF.

## Other stacks

- **React Native, KMP, .NET MAUI, Unity:** the same four SAF steps through
  their Android interop layer.
- **Native C/C++:** after the Java side opens the descriptor, pass the
  integer fd over JNI and use `fdopen(dup(fd), "rb")` with
  `llama_model_load_from_file_ptr` (not the `/proc/self/fd` path).
