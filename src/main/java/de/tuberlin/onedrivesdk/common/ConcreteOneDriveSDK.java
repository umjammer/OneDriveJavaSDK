package de.tuberlin.onedrivesdk.common;

import java.io.IOException;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.MalformedURLException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import de.tuberlin.onedrivesdk.OneDriveException;
import de.tuberlin.onedrivesdk.OneDriveSDK;
import de.tuberlin.onedrivesdk.drive.ConcreteOneDrive;
import de.tuberlin.onedrivesdk.drive.OneDrive;
import de.tuberlin.onedrivesdk.file.ConcreteOneFile;
import de.tuberlin.onedrivesdk.file.OneFile;
import de.tuberlin.onedrivesdk.folder.ConcreteOneFolder;
import de.tuberlin.onedrivesdk.folder.OneFolder;
import de.tuberlin.onedrivesdk.networking.ConcreteOneResponse;
import de.tuberlin.onedrivesdk.networking.OneDriveAuthenticationException;
import de.tuberlin.onedrivesdk.networking.OneDriveSession;
import de.tuberlin.onedrivesdk.networking.OneResponse;
import de.tuberlin.onedrivesdk.networking.PreparedRequest;
import de.tuberlin.onedrivesdk.networking.PreparedRequestMethod;
import de.tuberlin.onedrivesdk.uploadFile.UploadSession;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.json.simple.parser.ParseException;

import static java.lang.System.getLogger;


/**
 * This class provides the functionality to authenticate to OneDrive and handles the communication.
 */
public class ConcreteOneDriveSDK implements OneDriveSDK {

    private static final Logger logger = getLogger(ConcreteOneDriveSDK.class.getName());

    public static final Gson gson = new GsonBuilder().excludeFieldsWithoutExposeAnnotation().create();

    private static final String baseUrl = "https://api.onedrive.com/v1.0/";
    private final OneDriveSession session;

    /**
     * Instantiates a new ConcreteOneDriveSDK.
     *
     * @param session
     */
    private ConcreteOneDriveSDK(OneDriveSession session) {
        this.session = session;
    }

    /**
     * Instantiates a new ConcreteOneDriveSDK.
     *
     * @param clientId
     * @param clientSecret
     * @param scopes
     * @return OneDriveSDK
     */
    public static OneDriveSDK createOneDriveConnection(String clientId, String clientSecret,String redirect_uri,ExceptionEventHandler handler, OneDriveScope[] scopes) {
        OkHttpClient cli = new OkHttpClient().newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build();
        OneDriveSession session = OneDriveSession.initializeSession(cli, clientId, clientSecret,redirect_uri, scopes);
        return new ConcreteOneDriveSDK(session);
    }

    static OneDriveSDK createFromSession(OneDriveSession session) {
        return new ConcreteOneDriveSDK(session);
    }

    @Override
    public List<OneDrive> getAllDrives() throws IOException {
        String requestURL = "drives/";

        PreparedRequest request = new PreparedRequest(requestURL, PreparedRequestMethod.GET);
        String json = this.makeRequest(request).getBodyAsString();
        List<OneDrive> drives = ConcreteOneDrive.parseDrivesFromJson(json);

        for (OneDrive drive : drives) {
            ((ConcreteOneDrive)drive).setApi(this);
        }

        return drives;
    }

    @Override
    public OneDrive getDefaultDrive() throws IOException {
        String requestURL = "drive/";

        PreparedRequest request = new PreparedRequest(requestURL, PreparedRequestMethod.GET);

        String json = this.makeRequest(request).getBodyAsString();

        ConcreteOneDrive oneDrive = null;
        oneDrive = ConcreteOneDrive.fromJSON(json);
        oneDrive.setApi(this);

        return oneDrive;
    }

    @Override
    public OneDrive getDrive(String driveId) throws IOException {
        String requestURL = "drives/%s";

        PreparedRequest request = new PreparedRequest(String.format(requestURL, driveId), PreparedRequestMethod.GET);

        String json = this.makeRequest(request).getBodyAsString();

        ConcreteOneDrive oneDrive = ConcreteOneDrive.fromJSON(json);
        oneDrive.setApi(this);

        return oneDrive;
    }

    @Override
    public OneFolder getFolderById(String id) throws IOException {
        String requestURL = "drive/items/%s";

        PreparedRequest request = new PreparedRequest(String.format(requestURL, id), PreparedRequestMethod.GET);

        String json = this.makeRequest(request).getBodyAsString();
        ConcreteOneFolder oneFolder = ConcreteOneFolder.fromJSON(json);
        oneFolder.setApi(this);

        return oneFolder;
    }

    @Override
    public OneFolder getFolderByPath(String pathToFolder) throws IOException {
        return getFolderByPath(pathToFolder, null);
    }

    @Override
    public OneFolder getRootFolder() throws IOException {
        return getRootFolder(null);
    }

    @Override
    public OneFolder getRootFolder(OneDrive drive) throws IOException {
        PreparedRequest request;
        if (drive == null) {
            request = new PreparedRequest("drive/root", PreparedRequestMethod.GET);
        } else {
            request = new PreparedRequest(String.format("drives/%s/root/", drive.getId()), PreparedRequestMethod.GET);
        }

        String json = this.makeRequest(request).getBodyAsString();

        ConcreteOneFolder oneFolder = ConcreteOneFolder.fromJSON(json);
        oneFolder.setApi(this);

        return oneFolder;
    }

    @Override
    public OneFile getFileById(String id) throws IOException {
        String requestURL = "drive/items/%s";

        PreparedRequest request = new PreparedRequest(String.format(requestURL, id), PreparedRequestMethod.GET);

        String json = this.makeRequest(request).getBodyAsString();
        OneItem file = null;
        file = OneItem.fromJSON(json);
        file.setApi(this);
        return (OneFile) file;
    }

    @Override
    public OneFile getFileByPath(String pathToFile) throws IOException {
        return getFileByPath(pathToFile, null);
    }

    @Override
    public OneFolder getFolderByPath(String pathToFolder, OneDrive drive) throws IOException {

        String requestURL = (drive == null) ? "drive" : String.format("drives/%s", drive.getId());
        requestURL += "/%s";

        PreparedRequest request = new PreparedRequest(String.format(requestURL, this.convertPathToApiPath(pathToFolder)), PreparedRequestMethod.GET);

        String json = this.makeRequest(request).getBodyAsString();
        ConcreteOneFolder oneFolder = ConcreteOneFolder.fromJSON(json);
        oneFolder.setApi(this);

        return oneFolder;
    }

    @Override
    public OneFile getFileByPath(String pathToFile, OneDrive drive) throws IOException {
        String requestURL = (drive == null) ? "drive" : String.format("drives/%s", drive.getId());
        requestURL += "/%s";

        PreparedRequest request = new PreparedRequest(String.format(requestURL, this.convertPathToApiPath(pathToFile)), PreparedRequestMethod.GET);

        String json = this.makeRequest(request).getBodyAsString();
        OneItem file = OneItem.fromJSON(json);
        file.setApi(this);

        return (OneFile) file;
    }

    @Override
    public OneItem getItemByPath(String pathToFile) throws IOException {
        return getItemByPath(pathToFile, null);
    }

    public OneItem getItemByPath(String pathToFile, OneDrive drive) throws IOException {
        String requestURL = (drive == null) ? "drive" : String.format("drives/%s", drive.getId());
        requestURL += "/%s";

        PreparedRequest request = new PreparedRequest(String.format(requestURL, this.convertPathToApiPath(pathToFile)), PreparedRequestMethod.GET);

        String json = this.makeRequest(request).getBodyAsString();
        OneItem item = OneItem.fromJSON(json).setRawJson(json);
        item.setApi(this);

        return item;
    }

    @Override
    public void authenticate(String oAuthCode) throws IOException {
        OneDriveSession.authorizeSession(this.session, oAuthCode);
    }

    @Override
    public void authenticateWithRefreshToken(String refreshToken) throws IOException {
        OneDriveSession.refreshSession(this.session, refreshToken);
    }

    @Override
    public String getRefreshToken() throws OneDriveException {
        if(!this.session.isAuthenticated() || this.session.getRefreshToken() == null
                || this.session.getRefreshToken().isEmpty()){
            throw new OneDriveException("can not return a valid refreshToken");
        }
        return this.session.getRefreshToken();
    }

    @Override
    public void disconnect() throws IOException {
        this.session.terminate();
    }

    @Override
    public String getAuthenticationURL() {
        return session.getAccessURL();
    }

    @Override
    public boolean isAuthenticated() {
        return session.isAuthenticated();
    }

    @Override
    public UploadSession createUploadSession(OneFolder folder,
                                             String fileName) throws IOException {
        String requestURL = "drive/items/%s:/%s:/upload.createSession";

        String url = String.format(requestURL, folder.getId(), fileName);
        PreparedRequest request = new PreparedRequest(url, PreparedRequestMethod.POST);
        request.setBody(new byte[] {});

        String json = this.makeRequest(request).getBodyAsString();

        return gson.fromJson(json, UploadSession.class);
    }

    @Override
    public List<OneItem> getChildren(OneFolder concreteOneFolder, OneItemType type) throws IOException {
        String requestURL = String.format("drive/items/%s/children", concreteOneFolder.getId());

        PreparedRequest request = new PreparedRequest(requestURL, PreparedRequestMethod.GET);
        String json = this.makeRequest(request).getBodyAsString();

        List<OneItem> items = new ArrayList<>();
        try {
            String nextLink;
            do {
                List<OneItem> partialItems = OneItem.parseItemsFromJson(json, type);
//System.err.println("items: " + partialItems.size());
                items.addAll(partialItems);
                JSONObject root = (JSONObject) new JSONParser().parse(json);
                if (root.containsKey("@odata.nextLink")) {
                    nextLink = (String) root.get("@odata.nextLink");
//System.err.println("@odata.nextLink: " + nextLink);

                    request = new PreparedRequest(nextLink, PreparedRequestMethod.GET);
                    json = this.makeRequest(request).getBodyAsString();
                } else {
                    break;
                }
            } while (nextLink != null);

        } catch (ParseException e) {
            throw new OneDriveException("API - response could not be processed", e);
        }
        for (OneItem item : items) {
            item.setApi(this);
        }
        return items;
    }

    @Override
    public List<OneFolder> getChildFolder(OneFolder concreteOneFolder) throws IOException {
        List<OneFolder> folder = new ArrayList<>();
        for (OneItem item : this.getChildren(concreteOneFolder, OneItemType.FOLDER)) {
            folder.add((OneFolder) item);
        }

        return folder;
    }

    @Override
    public List<OneFile> getChildFiles(OneFolder concreteOneFolder) throws IOException {
        List<OneFile> files = new ArrayList<>();
        for (OneItem item : this.getChildren(concreteOneFolder, OneItemType.FILE)) {
            files.add((OneFile) item);
        }

        return files;
    }

    @Override
    public OneResponse makeRequest(String url, PreparedRequestMethod method, String json) throws IOException {
        PreparedRequest request = new PreparedRequest(url, method);
        request.addHeader("Content-Type", "application/json");
        if (json != null) {
            request.setBody(json.getBytes());
        }
        return makeRequest(request);
    }

    @Override
    public OneResponse makeRequest(PreparedRequest preparedRequest) throws IOException {

        if(!this.session.isAuthenticated()){
            throw new OneDriveAuthenticationException("Session is no longer valid. Look for a failure of the refresh Thread in the log.");
        }

        String url;
        RequestBody body = null;

        if (preparedRequest.getBody() != null) {
            body = RequestBody.create(preparedRequest.getBody(), null);
        }

        if (isCompleteURL(preparedRequest.getPath())) {
            url = preparedRequest.getPath();
        } else {
            url = String.format("%s%s?access_token=%s", this.baseUrl, preparedRequest.getPath(), session.getAccessToken());
        }

        //logger.log(Level.TRACE, "making request to %s".formatted(url));
        //logger.log(Level.TRACE, "making request to %s".formatted(url), new Exception("*** DUMMY ***"));

        Request.Builder builder = new Request.Builder().method(preparedRequest.getMethod(), body).url(url);

        for (String key : preparedRequest.getHeader().keySet()) {
            builder.addHeader(key, preparedRequest.getHeader().get(key));
        }

        //Add auth permanently to header with redirection
        builder.header("Authorization", "bearer " + session.getAccessToken());
        Request request = builder.build();

        Response getDrivesResponse = session.getClient().newCall(request).execute();
        return new ConcreteOneResponse(getDrivesResponse);
    }

    @Override
    public OneFolder createFolder(OneFolder folder, String name) throws IOException {
        return createFolder(folder, name, ConflictBehavior.RENAME);
    }

    @Override
    public OneFolder createFolder(OneFolder folder, String name, ConflictBehavior behavior) throws IOException {
        String requestURL = String.format("drive/items/%s/children", folder.getId());

        String createFolderJson = "{\"name\": \"" + name + "\", \"folder\": { }, \"@name.conflictBehavior\": \"" + behavior.name + "\"}";

        OneResponse response = makeRequest(requestURL, PreparedRequestMethod.POST, createFolderJson);

        if (response.getStatusCode() == 201) {
            ConcreteOneFolder createdFolder;
            try {
                createdFolder = ConcreteOneFolder.fromJSON(response.getBodyAsString());
            } catch (OneDriveException e) {
                throw new OneDriveException("API - response could not be processed", e.getCause());
            }
            createdFolder.setApi(this);
            return createdFolder;
        } else {
            throw new OneDriveException(response.toString());
        }
    }

    /**
     * Checks if the given URL is a syntactic correct url.
     *
     * @param url
     * @return boolean
     */
    private static boolean isCompleteURL(String url) {
        try {
            URL u = new URL(url); // this would check for the protocol
            u.toURI();// does the extra checking required for validation of URI
        } catch (URISyntaxException | MalformedURLException e) {
            // if exception then no url
            return false;
        }
        return true;
    }

    @Override
    public boolean deleteItem(OneItem oneItem) throws IOException {
        String requestURL = String.format("drive/items/%s", oneItem.getId());

        PreparedRequest request = new PreparedRequest(requestURL, PreparedRequestMethod.DELETE);
        OneResponse response = this.makeRequest(request);

        if (response.getStatusCode() == 204) {
            return true;
        } else {
            throw new OneDriveException(response.toString());
        }
    }

    /**
     * Converts a path to api specific path.
     * "/" -> "root/"
     * "/folder" -> "root:/folder:/"
     *
     * @param path
     * @return String
     */
    private static String convertPathToApiPath(String path) throws UnsupportedEncodingException {
        if (path.equals("/")) {
            return "root/";
        } else {
            path = removeSlashes(path);
            return "root:/" + URLEncoder.encode(path, StandardCharsets.UTF_8) + ":/";
        }
    }

    /**
     * Remove slashes from the beginning and the end.
     *
     * @param path
     * @return String
     */
    private static String removeSlashes(String path) {
        if (path.charAt(0) == '/') {
            path = path.substring(1);
        }
        if (path.charAt(path.length() - 1) == '/') {
            path = path.substring(0, path.length() - 1);
        }

        return path;
    }

    @Override
    public byte[] download(String fileID) throws IOException {
//        session.getClient().setFollowRedirects(false);

        String url = "drive/items/%s/content";
        url = String.format(url, fileID);

        PreparedRequest downloadRequest = new PreparedRequest(url, PreparedRequestMethod.GET);
        OneResponse getResponse = makeRequest(downloadRequest);
        PreparedRequest contentRequest = new PreparedRequest(getResponse.getHeader("Location"), PreparedRequestMethod.GET);
        OneResponse contentResponse = makeRequest(contentRequest);

        return contentResponse.getBodyAsBytes();
    }

    @Override
    public InputStream downloadAsStream(String fileID) throws IOException {
        String url = "drive/items/%s/content";
        url = String.format(url, fileID);

        PreparedRequest downloadRequest = new PreparedRequest(url, PreparedRequestMethod.GET);
        OneResponse getResponse = makeRequest(downloadRequest);
        PreparedRequest contentRequest = new PreparedRequest(getResponse.getHeader("Location"), PreparedRequestMethod.GET);
        OneResponse contentResponse = makeRequest(contentRequest);

        return contentResponse.getBodyAsStream();
    }

    @Override
    public OneFile copy(String id, String destinationId, String newName) throws IOException {
        ParentReference reference = new ParentReference();
        reference.setId(destinationId);

        OneDestinationItem destination = new OneDestinationItem(reference);

        if (newName != null)
            destination.setName(newName);

        String url = String.format("drive/items/%s/action.copy", id);
        String json = gson.toJson(destination);

        PreparedRequest request = new PreparedRequest(url, PreparedRequestMethod.POST);
        request.addHeader("Content-Type", "application/json");
        request.addHeader("Prefer", "respond-async");
        request.setBody(json.getBytes());

        OneResponse response = this.makeRequest(request);
        if (response.getStatusCode() != 202) {
            OneDriveError error = gson.fromJson(response.getBodyAsString(), OneDriveError.class);
            throw new OneDriveException("Request error: " + response.getStatusCode() + " " + error);
        }

        // the monitor never loops forever, see CopyMonitor
        CopyMonitor.Result result = new CopyMonitor(session.getClient()).monitor(response.getHeader("Location"));
logger.log(Level.DEBUG, "copy done: " + result);
        if (result.resourceId != null) {
            // the "resourceId" is a graph style id that api.onedrive.com may not accept,
            // so the new item is retrieved by the destination folder and the name (the copy fails on a name conflict)
            String name = newName != null ? newName : getFileById(id).getName();
            String itemUrl = String.format("drive/items/%s:/%s", destinationId, URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20"));
            response = makeRequest(new PreparedRequest(itemUrl, PreparedRequestMethod.GET));
            if (!response.wasSuccess()) {
                throw new OneDriveException("Request error: " + response.getStatusCode() + " " + response.getBodyAsString());
            }
            return (OneFile) ConcreteOneFile.fromJSON(response.getBodyAsString()).setApi(this);
        } else if (result.itemJson != null) {
            return (OneFile) ConcreteOneFile.fromJSON(result.itemJson).setApi(this);
        }
        response = makeRequest(new PreparedRequest(result.location, PreparedRequestMethod.GET));
        if (!response.wasSuccess()) {
            throw new OneDriveException("Request error: " + response.getStatusCode() + " " + response.getBodyAsString());
        }
        return (OneFile) ConcreteOneFile.fromJSON(response.getBodyAsString()).setApi(this);
    }

    @Override
    public OneItem move(String id, String destinationId) throws IOException {
        ParentReference reference = new ParentReference();
        reference.setId(destinationId);

        OneDestinationItem destination = new OneDestinationItem(reference);

        String url = String.format("drive/items/%s", id);
        String json = gson.toJson(destination);

        PreparedRequest request = new PreparedRequest(url, PreparedRequestMethod.PATCH);
        request.addHeader("Content-Type", "application/json");
        request.setBody(json.getBytes());

        OneResponse response = this.makeRequest(request);
        if (response.getStatusCode() != 200) {
            OneDriveError error = gson.fromJson(response.getBodyAsString(), OneDriveError.class);
            throw new OneDriveException("Request error: " + response.getStatusCode() + " " + error);
        }

        return OneItem.fromJSON(response.getBodyAsString()).setApi(this);
    }

    @Override
    public OneItem rename(String id, String parentId, String newName) throws IOException {
        ParentReference reference = new ParentReference();
        reference.setId(parentId);

        OneDestinationItem destination = new OneDestinationItem(reference);

        destination.setName(newName);

        String url = String.format("drive/items/%s", id);
        String json = gson.toJson(destination);

        PreparedRequest request = new PreparedRequest(url, PreparedRequestMethod.PATCH);
        request.addHeader("Content-Type", "application/json");
        request.setBody(json.getBytes());

        OneResponse response = this.makeRequest(request);
        if (response.getStatusCode() != 200) {
            OneDriveError error = gson.fromJson(response.getBodyAsString(), OneDriveError.class);
            throw new OneDriveException("Request error: " + response.getStatusCode() + " " + error);
        }

        String bodyJson = response.getBodyAsString();
        return OneItem.fromJSON(bodyJson).setRawJson(bodyJson).setApi(this);
    }

    /**
     * TODO is it right? because w/o itemId doesn't work.
     * @see "https://github.com/rgregg/WebhookValidationResponder/blob/0ef1e93cf50d03c7a285254273a49c45dca5d9b8/OneDriveWebhookTranslator/Controllers/SubscriptionController.cs"
     */
    @Override
    public Subscription subscribe(String notificationUrl, String clientState) throws IOException {
        SubscriptionRequest requestBean = new SubscriptionRequest(notificationUrl, clientState);

        String url = "drive/root/subscriptions";
        String json = gson.toJson(requestBean);

        PreparedRequest request = new PreparedRequest(url, PreparedRequestMethod.POST);
        request.addHeader("Content-Type", "application/json");
        request.setBody(json.getBytes());
logger.log(Level.INFO, url);
logger.log(Level.INFO, json);

        OneResponse response = this.makeRequest(request);
        if (response.getStatusCode() != 201) {
            OneDriveError error = gson.fromJson(response.getBodyAsString(), OneDriveError.class);
            throw new OneDriveException("Request error: " + response.getStatusCode() + " " + error);
        }

        String bodyJson = response.getBodyAsString();
        return Subscription.fromJSON(bodyJson).setRawJson(bodyJson).setApi(this);
    }

    /**
     * TODO argument should be Subscription
     * @param subscriptionId {@link Subscription#getId()}
     * @see "https://github.com/rgregg/WebhookValidationResponder/blob/0ef1e93cf50d03c7a285254273a49c45dca5d9b8/OneDriveWebhookTranslator/Controllers/SubscriptionController.cs"
     */
    public Subscription updateSubscription(String subscriptionId) throws IOException {
        SubscriptionUpdateRequest requestBean = new SubscriptionUpdateRequest();

        String url = String.format("drive/root/subscriptions/%s", subscriptionId);
        String json = gson.toJson(requestBean);

        PreparedRequest request = new PreparedRequest(url, PreparedRequestMethod.PATCH);
        request.addHeader("Content-Type", "application/json");
        request.setBody(json.getBytes());
logger.log(Level.INFO, url);
logger.log(Level.INFO, json);

        OneResponse response = this.makeRequest(request);
        if (response.getStatusCode() != 200) {
            OneDriveError error = gson.fromJson(response.getBodyAsString(), OneDriveError.class);
            throw new OneDriveException("Request error: " + response.getStatusCode() + " " + error);
        }

        String bodyJson = response.getBodyAsString();
        return Subscription.fromJSON(bodyJson).setRawJson(bodyJson).setApi(this);
    }

    /**
     * @param subscriptionId {@link Subscription#getId()}
     * @see "https://github.com/rgregg/WebhookValidationResponder/blob/0ef1e93cf50d03c7a285254273a49c45dca5d9b8/OneDriveWebhookTranslator/Controllers/SubscriptionController.cs"
     */
    public void deleteSubscription(String subscriptionId) throws IOException {
        String url = String.format("drive/root/subscriptions/%s", subscriptionId);

logger.log(Level.INFO, url);
        PreparedRequest request = new PreparedRequest(url, PreparedRequestMethod.DELETE);

        OneResponse response = this.makeRequest(request);
        if (response.getStatusCode() != 204) {
            OneDriveError error = gson.fromJson(response.getBodyAsString(), OneDriveError.class);
            throw new OneDriveException("Request error: " + response.getStatusCode() + " " + error);
        }
    }

    @Override
    public void startSessionAutoRefresh(Callback... callbacks) {
        this.session.startRefreshThread(callbacks);
    }
}
