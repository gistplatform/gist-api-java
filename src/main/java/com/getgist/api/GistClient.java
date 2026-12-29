package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/** Thread-safe entry point for the Gist REST API, supporting sync and CompletableFuture calls. */
public final class GistClient implements AutoCloseable {
  public static final String DEFAULT_BASE_URL = ClientConfig.DEFAULT_BASE_URL;

  public static Builder builder() {
    return new Builder();
  }

  private final Transport transport;
  private final String baseUrl;
  private final Contacts contacts;
  private final Conversations conversations;
  private final Events events;
  private final Tags tags;
  private final SubscriptionTypes subscriptionTypes;
  private final Segments segments;
  private final Forms forms;
  private final Campaigns campaigns;
  private final Teams teams;
  private final Teammates teammates;
  private final Companies companies;
  private final CompanyProperties companyProperties;
  private final Notes contactNotes;
  private final Notes companyNotes;
  private final Pipelines pipelines;
  private final Stages stages;
  private final Deals deals;
  private final Articles articles;
  private final Collections collections;
  private final HelpCenter helpCenter;
  private final ArticleRedirects articleRedirects;
  private final TicketTypes ticketTypes;
  private final TicketStates ticketStates;
  private final Tickets tickets;
  private final Ideas ideas;
  private final IdeaIssues ideaIssues;
  private final Insights insights;
  private final Boards boards;
  private final Roadmap roadmap;
  private final Posts posts;
  private final Assets assets;
  private final NewsCenters newsCenters;
  private final NewsItems newsItems;
  private final Ecommerce ecommerce;

  private GistClient(ClientConfig config, Transport.Hooks hooks) {
    this.baseUrl = config.baseUrl();
    this.transport = hooks == null ? new Transport(config) : new Transport(config, hooks);
    this.contacts = new Contacts(transport);
    this.conversations = new Conversations(transport);
    this.events = new Events(transport);
    this.tags = new Tags(transport);
    this.subscriptionTypes = new SubscriptionTypes(transport);
    this.segments = new Segments(transport);
    this.forms = new Forms(transport);
    this.campaigns = new Campaigns(transport);
    this.teams = new Teams(transport);
    this.teammates = new Teammates(transport);
    this.companies = new Companies(transport);
    this.companyProperties = new CompanyProperties(transport);
    this.contactNotes = new Notes(transport, "contacts");
    this.companyNotes = new Notes(transport, "companies");
    this.pipelines = new Pipelines(transport);
    this.stages = new Stages(transport);
    this.deals = new Deals(transport);
    this.articles = new Articles(transport);
    this.collections = new Collections(transport);
    this.helpCenter = new HelpCenter(transport);
    this.articleRedirects = new ArticleRedirects(transport);
    this.ticketTypes = new TicketTypes(transport);
    this.ticketStates = new TicketStates(transport);
    this.tickets = new Tickets(transport);
    this.ideas = new Ideas(transport);
    this.ideaIssues = new IdeaIssues(transport);
    this.insights = new Insights(transport);
    this.boards = new Boards(transport);
    this.roadmap = new Roadmap(transport);
    this.posts = new Posts(transport);
    this.assets = new Assets(transport);
    this.newsCenters = new NewsCenters(transport);
    this.newsItems = new NewsItems(transport);
    this.ecommerce = new Ecommerce(transport);
  }

  public String baseUrl() {
    return baseUrl;
  }

  public Contacts contacts() {
    return contacts;
  }

  public Conversations conversations() {
    return conversations;
  }

  public Events events() {
    return events;
  }

  public Tags tags() {
    return tags;
  }

  public SubscriptionTypes subscriptionTypes() {
    return subscriptionTypes;
  }

  public Segments segments() {
    return segments;
  }

  public Forms forms() {
    return forms;
  }

  public Campaigns campaigns() {
    return campaigns;
  }

  public Teams teams() {
    return teams;
  }

  public Teammates teammates() {
    return teammates;
  }

  public Companies companies() {
    return companies;
  }

  public CompanyProperties companyProperties() {
    return companyProperties;
  }

  public Notes contactNotes() {
    return contactNotes;
  }

  public Notes companyNotes() {
    return companyNotes;
  }

  public Pipelines pipelines() {
    return pipelines;
  }

  public Stages stages() {
    return stages;
  }

  public Deals deals() {
    return deals;
  }

  public Articles articles() {
    return articles;
  }

  public Collections collections() {
    return collections;
  }

  public HelpCenter helpCenter() {
    return helpCenter;
  }

  public ArticleRedirects articleRedirects() {
    return articleRedirects;
  }

  public TicketTypes ticketTypes() {
    return ticketTypes;
  }

  public TicketStates ticketStates() {
    return ticketStates;
  }

  public Tickets tickets() {
    return tickets;
  }

  public Ideas ideas() {
    return ideas;
  }

  public IdeaIssues ideaIssues() {
    return ideaIssues;
  }

  public Insights insights() {
    return insights;
  }

  public Boards boards() {
    return boards;
  }

  public Roadmap roadmap() {
    return roadmap;
  }

  public Posts posts() {
    return posts;
  }

  public Assets assets() {
    return assets;
  }

  public NewsCenters newsCenters() {
    return newsCenters;
  }

  public NewsItems newsItems() {
    return newsItems;
  }

  public Ecommerce ecommerce() {
    return ecommerce;
  }

  public JsonNode tokenInfo() {
    return transport.request(Request.get("/token/info").expect("workspace_id").build());
  }

  public CompletableFuture<JsonNode> tokenInfoAsync() {
    try {
      return transport.requestAsync(
          Request.get("/token/info").expect("workspace_id").build());
    } catch (RuntimeException e) {
      return CompletableFuture.failedFuture(e);
    }
  }

  @Override
  public void close() {
    transport.close();
  }

  @Override
  public String toString() {
    return "#<GistClient base_url=\"" + baseUrl + "\">";
  }

  public static final class Builder {
    private String accessToken;
    private String baseUrl = ClientConfig.DEFAULT_BASE_URL;
    private Duration openTimeout = ClientConfig.DEFAULT_OPEN_TIMEOUT;
    private Duration readTimeout = ClientConfig.DEFAULT_READ_TIMEOUT;
    private int maxRetries = ClientConfig.DEFAULT_MAX_RETRIES;
    private Transport.Hooks hooks;

    private Builder() {
    }

    public Builder accessToken(String accessToken) {
      this.accessToken = accessToken;
      return this;
    }

    public Builder baseUrl(String baseUrl) {
      this.baseUrl = baseUrl;
      return this;
    }

    public Builder openTimeout(Duration openTimeout) {
      this.openTimeout = openTimeout;
      return this;
    }

    public Builder readTimeout(Duration readTimeout) {
      this.readTimeout = readTimeout;
      return this;
    }

    public Builder maxRetries(int maxRetries) {
      this.maxRetries = maxRetries;
      return this;
    }

    Builder hooks(Transport.Hooks hooks) {
      this.hooks = hooks;
      return this;
    }

    public GistClient build() {
      ClientConfig config = new ClientConfig(
          accessToken, baseUrl, openTimeout, readTimeout, maxRetries);
      return new GistClient(config, hooks);
    }
  }
}
