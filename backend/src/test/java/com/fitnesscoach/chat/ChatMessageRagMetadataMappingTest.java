package com.fitnesscoach.chat;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.Column;
import java.lang.reflect.Field;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.junit.jupiter.api.Test;

class ChatMessageRagMetadataMappingTest {

  @Test
  void mapsRagMetadataAsRequiredJsonb() throws Exception {
    Field field = ChatMessage.class.getDeclaredField("ragMetadata");
    JdbcTypeCode jdbcType = field.getAnnotation(JdbcTypeCode.class);
    Column column = field.getAnnotation(Column.class);

    assertThat(jdbcType).isNotNull();
    assertThat(jdbcType.value()).isEqualTo(SqlTypes.JSON);
    assertThat(column).isNotNull();
    assertThat(column.name()).isEqualTo("rag_metadata");
    assertThat(column.nullable()).isFalse();
    assertThat(column.columnDefinition()).isEqualTo("jsonb");
  }

  @Test
  void builderAndPrePersistKeepLegacySafeEmptyObject() {
    ChatMessage built = ChatMessage.builder().build();
    assertThat(built.getRagMetadata()).isEqualTo("{}");

    built.setRagMetadata(" ");
    built.prePersist();

    assertThat(built.getRagMetadata()).isEqualTo("{}");
    assertThat(built.getCreatedAt()).isNotNull();
  }
}
