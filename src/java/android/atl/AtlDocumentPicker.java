package android.atl;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.FileUtils;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.OpenableColumns;
import android.util.Slog;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

public class AtlDocumentPicker extends Activity {
	private static final String TAG = "AtlDocumentPicker";

	private static final int ROW_ROOT = 0;
	private static final int ROW_DIR = 1;
	private static final int ROW_FILE = 2;
	private static final int ROW_CHOOSE = 3;
	private static final int ROW_REPLACE = 4;
	private static final int ROW_KEEP = 5;

	private static class Row {
		final int kind;
		final String label;
		final File file;

		Row(int kind, String label, File file) {
			this.kind = kind;
			this.label = label;
			this.file = file;
		}
	}

	private String action;
	private String[] acceptMimes;
	private File dir;
	private File replaceTarget;
	private List<AtlExternalStorageProvider.Root> roots;
	private final List<Row> rows = new ArrayList<Row>();
	private TextView title;
	private EditText name;
	private ListView list;
	private RowAdapter adapter;

	public static boolean handles(Intent intent) {
		String action = intent.getAction();
		return Intent.ACTION_OPEN_DOCUMENT.equals(action) || Intent.ACTION_GET_CONTENT.equals(action)
		    || Intent.ACTION_CREATE_DOCUMENT.equals(action) || Intent.ACTION_OPEN_DOCUMENT_TREE.equals(action)
		    || (intent.getComponent() == null && intent.getPackage() == null && sharedFile(intent) != null);
	}

	/** The file of a share. The TV has no app that takes a share, so the user saves the file. */
	private static Uri sharedFile(Intent intent) {
		if (!Intent.ACTION_SEND.equals(intent.getAction()))
			return null;
		Object stream = intent.getExtras() != null ? intent.getExtras().get(Intent.EXTRA_STREAM) : null;
		return stream instanceof Uri ? (Uri)stream : null;
	}

	private String proposedName() {
		Uri shared = sharedFile(getIntent());
		if (shared == null)
			return getIntent().getStringExtra(Intent.EXTRA_TITLE);
		try (Cursor cursor = getContentResolver().query(shared, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
			if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null)
				return cursor.getString(0);
		} catch (RuntimeException e) {
			Slog.w(TAG, "no name for " + shared + ": " + e);
		}
		return shared.getLastPathSegment();
	}

	private class RowAdapter extends BaseAdapter {
		@Override
		public int getCount() {
			return rows.size();
		}

		@Override
		public Object getItem(int position) {
			return rows.get(position);
		}

		@Override
		public long getItemId(int position) {
			return position;
		}

		@Override
		public View getView(int position, View convertView, ViewGroup parent) {
			TextView view = convertView instanceof TextView ? (TextView)convertView : new TextView(AtlDocumentPicker.this);
			Row row = rows.get(position);
			view.setText(row.kind == ROW_DIR ? row.label + "/" : row.label);
			view.setTextSize(22);
			AtlBar.style(view, false, Color.WHITE);
			view.setPadding(32, 16, 32, 16);
			return view;
		}
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Intent intent = getIntent();
		action = intent.getAction();
		String[] mimes = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES);
		if (mimes != null && mimes.length > 0)
			acceptMimes = mimes;
		else
			acceptMimes = new String[] {intent.getType() != null ? intent.getType() : "*/*"};

		LinearLayout layout = new LinearLayout(this);
		layout.setOrientation(LinearLayout.VERTICAL);
		layout.setBackgroundColor(AtlBar.PAGE);
		title = new TextView(this);
		title.setTextSize(26);
		AtlBar.style(title, true, Color.WHITE);
		title.setPadding(32, 24, 32, 16);
		layout.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		if (creating()) {
			name = new EditText(this);
			String proposed = proposedName();
			name.setText(proposed != null ? proposed : "untitled");
			name.setSingleLine(true);
			AtlBar.style(name, false, Color.WHITE);
			layout.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		}
		list = new ListView(this);
		adapter = new RowAdapter();
		list.setAdapter(adapter);
		list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
			@Override
			public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
				onRowClick(rows.get(position));
			}
		});
		layout.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
		setContentView(layout);

		show(initialDir((Uri)intent.getParcelableExtra(DocumentsContract.EXTRA_INITIAL_URI)));
		list.requestFocus();
	}

	private static File initialDir(Uri uri) {
		if (uri == null || !DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY.equals(uri.getAuthority()))
			return null;
		try {
			String docId = DocumentsContract.isTreeUri(uri) && uri.getPathSegments().size() == 2 ? DocumentsContract.getTreeDocumentId(uri) : DocumentsContract.getDocumentId(uri);
			File file = AtlExternalStorageProvider.getFileForDocId(docId);
			return file.isDirectory() ? file : file.getParentFile();
		} catch (IllegalArgumentException | FileNotFoundException e) {
			return null;
		}
	}

	private File appFilesDir() {
		try {
			File files = getFilesDir().getCanonicalFile();
			return files.equals(AtlExternalStorageProvider.getPrimaryDir()) ? null : files;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	private boolean isTop(File file) {
		if (file.equals(appFilesDir()))
			return true;
		for (AtlExternalStorageProvider.Root root : roots)
			if (root.dir.equals(file))
				return true;
		return false;
	}

	private String rootTitle(File file) {
		if (file.equals(appFilesDir()))
			return "App files";
		for (AtlExternalStorageProvider.Root root : roots)
			if (root.dir.equals(file))
				return root.title;
		return file.getName();
	}

	private boolean blockedFromTree(File file) {
		try {
			return AtlExternalStorageProvider.shouldBlockFromTree(roots, AtlExternalStorageProvider.getDocIdForFile(roots, file));
		} catch (FileNotFoundException e) {
			return true;
		}
	}

	private boolean pickingTree() {
		return Intent.ACTION_OPEN_DOCUMENT_TREE.equals(action);
	}

	private boolean creating() {
		return Intent.ACTION_CREATE_DOCUMENT.equals(action) || Intent.ACTION_SEND.equals(action);
	}

	private boolean accepts(String mimeType) {
		for (String accept : acceptMimes) {
			if (accept == null)
				continue;
			int slash = accept.indexOf('/');
			if (accept.equals("*/*") || accept.equals("*") || accept.equalsIgnoreCase(mimeType))
				return true;
			if (slash > 0 && accept.substring(slash + 1).equals("*") && mimeType.regionMatches(true, 0, accept, 0, slash + 1))
				return true;
		}
		return false;
	}

	private void show(File newDir) {
		dir = newDir;
		replaceTarget = null;
		roots = AtlExternalStorageProvider.getRoots();
		rows.clear();
		if (dir == null) {
			title.setText("Choose a location");
			rows.add(new Row(ROW_ROOT, roots.get(0).title, roots.get(0).dir));
			File files = appFilesDir();
			if (files != null)
				rows.add(new Row(ROW_ROOT, "App files", files));
			for (int i = 1; i < roots.size(); i++)
				rows.add(new Row(ROW_ROOT, roots.get(i).title, roots.get(i).dir));
		} else {
			title.setText(rootTitle(dir));
			if (pickingTree() && !blockedFromTree(dir))
				rows.add(new Row(ROW_CHOOSE, "Use this folder", dir));
			else if (creating())
				rows.add(new Row(ROW_CHOOSE, "Save here", dir));
			File[] children = AtlExternalStorageProvider.listChildren(roots, dir).toArray(new File[0]);
			Arrays.sort(children, new Comparator<File>() {
				@Override
				public int compare(File a, File b) {
					if (a.isDirectory() != b.isDirectory())
						return a.isDirectory() ? -1 : 1;
					return a.getName().compareToIgnoreCase(b.getName());
				}
			});
			for (File child : children) {
				if (child.getName().startsWith("."))
					continue;
				if (child.isDirectory())
					rows.add(new Row(ROW_DIR, child.getName(), child));
				else if (!pickingTree() && accepts(AtlExternalStorageProvider.getTypeForFile(child)))
					rows.add(new Row(ROW_FILE, child.getName(), child));
			}
		}
		adapter.notifyDataSetChanged();
		list.setSelection(0);
	}

	private void onRowClick(Row row) {
		try {
			if (row.kind == ROW_ROOT || row.kind == ROW_DIR) {
				show(row.file);
			} else if (row.kind == ROW_FILE && creating()) {
				askReplace(row.file);
			} else if (row.kind == ROW_KEEP) {
				show(dir);
			} else if (row.kind == ROW_FILE || row.kind == ROW_REPLACE) {
				finishPicking(DocumentsContract.buildDocumentUri(DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY, AtlExternalStorageProvider.getDocIdForFile(row.file)));
			} else if (pickingTree()) {
				finishPicking(DocumentsContract.buildTreeDocumentUri(DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY, AtlExternalStorageProvider.getDocIdForFile(row.file)));
			} else if (creating()) {
				String mimeType = getIntent().getType() != null ? getIntent().getType() : "application/octet-stream";
				String docId = AtlExternalStorageProvider.createDocument(AtlExternalStorageProvider.getDocIdForFile(row.file), mimeType, name.getText().toString());
				finishPicking(DocumentsContract.buildDocumentUri(DocumentsContract.EXTERNAL_STORAGE_PROVIDER_AUTHORITY, docId));
			}
		} catch (FileNotFoundException | RuntimeException e) {
			Slog.w(TAG, "cannot use " + row.file + ": " + e);
		}
	}

	private void askReplace(File file) {
		replaceTarget = file;
		rows.clear();
		title.setText("Replace " + file.getName() + "?");
		rows.add(new Row(ROW_REPLACE, "Replace", file));
		rows.add(new Row(ROW_KEEP, "Cancel", file));
		adapter.notifyDataSetChanged();
		list.setSelection(0);
	}

	private void saveShared(Uri source, Uri target) {
		title.setText("Saving…");
		list.setEnabled(false);
		new Thread(new Runnable() {
			@Override
			public void run() {
				boolean saved = false;
				try (InputStream in = getContentResolver().openInputStream(source);
				     OutputStream out = getContentResolver().openOutputStream(target, "wt")) {
					FileUtils.copy(in, out);
					saved = true;
				} catch (IOException | RuntimeException e) {
					Slog.w(TAG, "cannot save " + source + ": " + e);
				}
				int result = saved ? RESULT_OK : RESULT_CANCELED;
				runOnUiThread(new Runnable() {
					@Override
					public void run() {
						setResult(result);
						finish();
					}
				});
			}
		}, TAG).start();
	}

	private void finishPicking(Uri uri) {
		Uri shared = sharedFile(getIntent());
		if (shared != null) {
			saveShared(shared, uri);
			return;
		}
		Intent result = new Intent();
		result.setData(uri);
		if (Intent.ACTION_GET_CONTENT.equals(action))
			result.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
		else if (pickingTree())
			result.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
		else
			result.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
		AtlUriGrants.grant(uri, result.getFlags());
		setResult(RESULT_OK, result);
		finish();
	}

	@Override
	public void onBackPressed() {
		if (dir == null) {
			setResult(RESULT_CANCELED);
			finish();
			return;
		}
		if (replaceTarget != null)
			show(dir);
		else if (isTop(dir))
			show(null);
		else
			show(dir.getParentFile());
	}
}
