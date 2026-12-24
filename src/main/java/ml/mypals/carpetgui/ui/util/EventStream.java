package ml.mypals.carpetgui.ui.util;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public class EventStream<T> {
   protected final Function<List<T>, T> sinkFactory;
   protected final List<T> subscribers = new ArrayList<>();
   protected T sink;

   public EventStream(Function<List<T>, T> sinkFactory) {
      this.sinkFactory = sinkFactory;
      this.regenerateSink();
   }

   public T sink() {
      return this.sink;
   }

   public Subscription subscribe(T subscriber) {
      this.addSubscriber(subscriber);
      return new Subscription(subscriber);
   }

   public void addSubscriber(T subscriber) {
      if (subscriber == null) {
         return;
      }
      for (T existing : this.subscribers) {
         if (existing == subscriber) {
            return;
         }
      }
      this.subscribers.add(subscriber);
      this.regenerateSink();
   }

   public void removeSubscriber(T subscriber) {
      if (subscriber != null && this.subscribers.remove(subscriber)) {
         this.regenerateSink();
      }
   }

   protected void regenerateSink() {
      // Dispatch over a snapshot: subscribers may cancel (or subscribe) while
      // an event is being delivered, which must not CME or re-enter this list.
      this.sink = (T)this.sinkFactory.apply(new ArrayList<>(this.subscribers));
   }

   public class Subscription {
      protected final T subscriber;

      public Subscription(T subscriber) {
         this.subscriber = subscriber;
      }

      public void cancel() {
         EventStream.this.removeSubscriber(this.subscriber);
      }
   }
}
