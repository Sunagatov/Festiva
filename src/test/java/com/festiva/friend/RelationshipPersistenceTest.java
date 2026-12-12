package com.festiva.friend;

import com.festiva.IntegrationTestBase;
import com.festiva.friend.entity.Friend;
import com.festiva.friend.entity.Relationship;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;

import static org.assertj.core.api.Assertions.assertThat;

class RelationshipPersistenceTest extends IntegrationTestBase {
    @Autowired MongoTemplate mongo;

    @Test
    void expandedRelationshipsPersistAsStableNamesAndReadBackWithoutMigration() {
        long fixtureOwner = 97531L;
        try {
            for (Relationship relationship : Relationship.values()) {
                Friend fixture = new Friend("Fixture " + relationship.name(), null, 3, 15, relationship);
                fixture.setTelegramUserId(fixtureOwner);
                mongo.insert(fixture);

                Document raw = mongo.getCollection("friends").find(new Document("_id", new org.bson.types.ObjectId(fixture.getId()))).first();
                assertThat(raw).isNotNull();
                assertThat(raw.getString("relationship")).isEqualTo(relationship.name());
                Friend reloaded = mongo.findById(fixture.getId(), Friend.class);
                assertThat(reloaded).isNotNull();
                assertThat(reloaded.getRelationship()).isEqualTo(relationship);
                assertThat(reloaded.hasYear()).isFalse();
            }
        } finally {
            mongo.remove(Query.query(Criteria.where("telegramUserId").is(fixtureOwner)), Friend.class);
        }
    }
}
