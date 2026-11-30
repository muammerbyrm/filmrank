package com.animeswipe.data.anilist;

import java.util.List;
import java.util.Map;

/**
 * AniList GraphQL API (https://graphql.anilist.co) istek ve yanıt DTO'ları.
 */
public final class AniListDtos {
    private AniListDtos() {
    }

    public static class GraphQlRequest {
        public final String query;
        public final Map<String, Object> variables;

        public GraphQlRequest(String query, Map<String, Object> variables) {
            this.query = query;
            this.variables = variables;
        }
    }

    public static class Response {
        public Data data;
    }

    public static class Data {
        public Page Page;
    }

    public static class Page {
        public PageInfo pageInfo;
        public List<Media> media;
    }

    public static class PageInfo {
        public int currentPage;
        public boolean hasNextPage;
    }

    public static class Media {
        public int id;
        public Title title;
        public List<String> genres;
        public Integer averageScore;
        public String description;
        public Integer episodes;
        public Integer seasonYear;
        public String status;
        public String format;
        public FuzzyDate startDate;
        public NextAiringEpisode nextAiringEpisode;
        public CoverImage coverImage;
        public Trailer trailer;
        public StudioConnection studios;
        public RelationConnection relations;
    }

    public static class FuzzyDate {
        public Integer year;
        public Integer month;
        public Integer day;
    }

    public static class NextAiringEpisode {
        public Integer episode;
        public Long airingAt;
    }

    public static class RelationConnection {
        public List<RelationEdge> edges;
    }

    public static class RelationEdge {
        public String relationType;
        public RelationNode node;
    }

    public static class RelationNode {
        public int id;
        public String type;
        public String format;
        public String status;
        public Title title;
        public FuzzyDate startDate;
        public NextAiringEpisode nextAiringEpisode;
    }

    public static class Title {
        public String romaji;
        public String english;
    }

    public static class CoverImage {
        public String large;
        public String extraLarge;
    }

    public static class Trailer {
        public String id;
        public String site;
    }

    public static class StudioConnection {
        public List<StudioNode> nodes;
    }

    public static class StudioNode {
        public String name;
    }
}
