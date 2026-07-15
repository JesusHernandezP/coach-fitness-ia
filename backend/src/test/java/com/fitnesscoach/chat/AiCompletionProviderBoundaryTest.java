package com.fitnesscoach.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.fitnesscoach.coach.WeeklyReviewService;
import java.lang.reflect.Field;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class AiCompletionProviderBoundaryTest {

  @Test
  void businessServicesDependOnProviderNeutralPort() {
    assertDependsOnPort(AiCoachService.class);
    assertDependsOnPort(FoodEstimationService.class);
    assertDependsOnPort(WeeklyReviewService.class);
  }

  @Test
  void groqIsOnlyTheCurrentAdapter() {
    assertThat(AiCompletionClient.class).isAssignableFrom(GroqClient.class);
  }

  private void assertDependsOnPort(Class<?> serviceType) {
    assertThat(Arrays.stream(serviceType.getDeclaredFields()).map(Field::getType))
        .contains(AiCompletionClient.class)
        .doesNotContain(GroqClient.class);
  }
}
